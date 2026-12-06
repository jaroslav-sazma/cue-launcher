package app.cue.launcher.data.tv

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface TvKeySealer {

    fun seal(plain: ByteArray): TvSealedKey?

    fun open(sealed: TvSealedKey): ByteArray?

    fun destroy()
}

// The pair keys of the paired TVs, and a News key on its way to one, under one Keystore key. The last
// TV to go takes the key with it, so nothing sealed before opens again.
object TvKeyCipher : TvKeySealer {

    override fun seal(plain: ByteArray): TvSealedKey? = guarded("seal") {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        TvSealedKey(iv = encode(cipher.iv), data = encode(cipher.doFinal(plain)))
    }

    override fun open(sealed: TvSealedKey): ByteArray? = guarded("open") {
        existingKey()?.let { key ->
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, decode(sealed.iv)))
            cipher.doFinal(decode(sealed.data))
        }
    }

    override fun destroy() {
        guarded("destroy") { KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(ALIAS) }
    }

    @Suppress("TooGenericExceptionCaught")
    private inline fun <T> guarded(what: String, block: () -> T): T? = try {
        block()
    } catch (cause: GeneralSecurityException) {
        Log.w(TAG, "Could not $what a TV key (${cause::class.java.simpleName})")
        null
    } catch (cause: ProviderException) {
        Log.w(TAG, "Could not $what a TV key (${cause::class.java.simpleName})")
        null
    } catch (cause: IllegalArgumentException) {
        Log.w(TAG, "Could not $what a TV key (${cause::class.java.simpleName})")
        null
    } catch (cause: IOException) {
        Log.w(TAG, "KeyStore unavailable (${cause::class.java.simpleName})")
        null
    }

    private fun existingKey(): SecretKey? {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        return (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }

    // Two seals racing would each generate a key under the alias, and the second would orphan what
    // the first sealed.
    @Synchronized
    private fun key(): SecretKey {
        existingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun decode(text: String): ByteArray = Base64.getDecoder().decode(text)

    private const val PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "cue.tv.pairs"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val TAG = "CueTv"
}
