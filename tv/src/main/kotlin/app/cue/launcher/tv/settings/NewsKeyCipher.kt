package app.cue.launcher.tv.settings

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import kotlinx.serialization.Serializable
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class SealedSecret(val iv: String, val data: String)

// The Streaming Availability key sealed under a Keystore key, as the phone seals its Home Assistant
// token (03-IMPLEMENTACE.md §3.3). The Keystore is per Android user, so each TV profile has its own.
val NewsKeyCipher = KeystoreCipher(alias = "cue.tv.news.key", tag = "CueTvNewsKey")

// A secret sealed with AES-GCM under a Keystore key of its own alias.
class KeystoreCipher(private val alias: String, private val tag: String) {

    fun seal(plain: String): SealedSecret? = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        SealedSecret(iv = encode(cipher.iv), data = encode(data))
    } catch (cause: GeneralSecurityException) {
        Log.w(tag, "Failed to encrypt the key (${cause::class.java.simpleName})")
        null
    } catch (cause: ProviderException) {
        Log.w(tag, "Failed to encrypt the key (${cause::class.java.simpleName})")
        null
    } catch (cause: IOException) {
        Log.w(tag, "KeyStore unavailable (${cause::class.java.simpleName})")
        null
    }

    fun open(sealed: SealedSecret): String? = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, decode(sealed.iv)))
        cipher.doFinal(decode(sealed.data)).toString(Charsets.UTF_8)
    } catch (cause: GeneralSecurityException) {
        Log.w(tag, "Failed to decrypt the key — the user will enter it again (${cause::class.java.simpleName})")
        null
    } catch (cause: ProviderException) {
        Log.w(tag, "Failed to decrypt the key — the user will enter it again (${cause::class.java.simpleName})")
        null
    } catch (cause: IllegalArgumentException) {
        Log.w(tag, "The stored key is unreadable (${cause::class.java.simpleName})")
        null
    } catch (cause: IOException) {
        Log.w(tag, "KeyStore unavailable (${cause::class.java.simpleName})")
        null
    }

    // Two saves racing on Dispatchers.IO would each generate a key under the alias, and the second
    // would orphan what the first sealed.
    @Synchronized
    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun decode(text: String): ByteArray = Base64.getDecoder().decode(text)

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BITS = 256
        const val TAG_BITS = 128
    }
}

// What a pasted or typed key is stored as: trimmed, and nothing at all when it is blank or carries
// anything but printable ASCII without spaces, which no key of either provider does and which a
// header could not carry.
fun normalizedNewsKey(input: String): String? =
    input.trim().takeIf { key -> key.isNotEmpty() && key.all { it in NEWS_KEY_CHARS } }

private val NEWS_KEY_CHARS = '!'..'~'
