package app.cue.launcher.tv.manage

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.ProviderException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

sealed interface PinCheck {
    data object Right : PinCheck

    data object Wrong : PinCheck

    data class Locked(val until: Long) : PinCheck

    // The Keystore no longer holds the key the PIN was stored under.
    data object Unreadable : PinCheck
}

// The parent PIN of a child's profile. It is stored as an HMAC under a Keystore key that never
// leaves the TV's Keystore, so the file alone cannot be tried offline; on the TV, five wrong tries
// lock it, for 30 seconds and twice as long with every wrong try after.
class PinGate(
    private val mac: (salt: ByteArray, pin: String) -> ByteArray?,
    private val clock: () -> Long,
    private val random: SecureRandom = SecureRandom(),
) {

    fun wanted(kidProfile: Boolean, state: ManageState): Boolean = kidProfile && !state.pinOff

    // Null when the Keystore could not make the HMAC; nothing is stored then.
    fun create(pin: String): StoredPin? {
        require(isPin(pin)) { "a PIN has $MIN_DIGITS to $MAX_DIGITS digits" }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val tag = mac(salt, pin) ?: return null
        return StoredPin(encode(salt), encode(tag))
    }

    fun check(state: ManageState, pin: String): PinCheck {
        val stored = state.pin
        val locked = state.pinLockedUntil > clock()
        val tag = stored?.takeUnless { locked }?.let { mac(decode(it.salt), pin) }
        return when {
            locked -> PinCheck.Locked(state.pinLockedUntil)
            stored == null || tag == null -> PinCheck.Unreadable
            MessageDigest.isEqual(tag, decode(stored.mac)) -> PinCheck.Right
            else -> PinCheck.Wrong
        }
    }

    // The state after a check: a right PIN clears the count, a wrong one adds to it and, from the
    // fifth on, locks.
    fun after(state: ManageState, check: PinCheck): ManageState = when (check) {
        PinCheck.Right -> state.copy(pinFailures = 0, pinLockedUntil = 0)
        PinCheck.Wrong -> {
            val failures = state.pinFailures + 1
            val lock = if (failures < FREE_TRIES) 0 else lockMillis(failures - FREE_TRIES)
            state.copy(pinFailures = failures, pinLockedUntil = if (lock > 0) clock() + lock else 0)
        }
        is PinCheck.Locked, PinCheck.Unreadable -> state
    }

    private fun lockMillis(beyond: Int): Long =
        (FIRST_LOCK_MILLIS shl beyond.coerceAtMost(MAX_DOUBLINGS)).coerceAtMost(MAX_LOCK_MILLIS)

    companion object {
        const val MIN_DIGITS = 4
        const val MAX_DIGITS = 8
        const val FREE_TRIES = 5
        const val FIRST_LOCK_MILLIS = 30_000L
        const val MAX_LOCK_MILLIS = 15 * 60_000L
        private const val MAX_DOUBLINGS = 5
        private const val SALT_BYTES = 16

        fun isPin(text: String): Boolean = text.length in MIN_DIGITS..MAX_DIGITS && text.all { it in '0'..'9' }

        private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

        private fun decode(text: String): ByteArray = Base64.getDecoder().decode(text)
    }
}

// HMAC-SHA256 under a Keystore key of its own. Per Android user, as every Keystore key is.
object KeystorePinMac {

    fun mac(salt: ByteArray, pin: String): ByteArray? = try {
        Mac.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256).run {
            init(key())
            update(salt)
            doFinal(pin.encodeToByteArray())
        }
    } catch (cause: GeneralSecurityException) {
        null.also { Log.w(TAG, "No PIN key (${cause::class.java.simpleName})") }
    } catch (cause: ProviderException) {
        null.also { Log.w(TAG, "No PIN key (${cause::class.java.simpleName})") }
    } catch (cause: IOException) {
        null.also { Log.w(TAG, "KeyStore unavailable (${cause::class.java.simpleName})") }
    }

    // Trap: a second key generated under the alias would make the stored PIN unreadable for good.
    @Synchronized
    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, PROVIDER)
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN).build())
        return generator.generateKey()
    }

    private const val PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "cue.tv.manage.pin"
    private const val TAG = "CueTvManage"
}
