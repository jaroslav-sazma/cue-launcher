package app.cue.launcher.system.bridge

import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object ChaCha20Poly1305 {

    const val KEY_BYTES = 32
    const val NONCE_BYTES = 12
    const val TAG_BYTES = 16

    private const val KEY_ALGORITHM = "ChaCha20"

    // Conscrypt names the AEAD "ChaCha20/Poly1305/NoPadding", the JDK only "ChaCha20-Poly1305".
    private val transformation: String by lazy {
        listOf("ChaCha20/Poly1305/NoPadding", "ChaCha20-Poly1305").firstOrNull { name ->
            try {
                Cipher.getInstance(name)
                true
            } catch (_: GeneralSecurityException) {
                false
            }
        } ?: throw NoSuchAlgorithmException("no ChaCha20-Poly1305 provider")
    }

    fun seal(key: ByteArray, nonce: ByteArray, aad: ByteArray, plaintext: ByteArray): ByteArray =
        cipher(Cipher.ENCRYPT_MODE, key, nonce, aad).doFinal(plaintext)

    fun open(key: ByteArray, nonce: ByteArray, aad: ByteArray, ciphertext: ByteArray): ByteArray =
        cipher(Cipher.DECRYPT_MODE, key, nonce, aad).doFinal(ciphertext)

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, aad: ByteArray): Cipher {
        require(key.size == KEY_BYTES) { "a ChaCha20-Poly1305 key has $KEY_BYTES bytes" }
        require(nonce.size == NONCE_BYTES) { "a ChaCha20-Poly1305 nonce has $NONCE_BYTES bytes" }
        return Cipher.getInstance(transformation).apply {
            init(mode, SecretKeySpec(key, KEY_ALGORITHM), IvParameterSpec(nonce))
            updateAAD(aad)
        }
    }
}

private const val MAX_FIELD_BYTES = 0xFFFF

// lp() of the bridge protocol: each field behind its u16be length.
fun lengthPrefixed(vararg fields: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    fields.forEach { field ->
        require(field.size <= MAX_FIELD_BYTES) { "a ${field.size}-byte field does not fit a u16 length" }
        out.write(field.size ushr Byte.SIZE_BITS)
        out.write(field.size)
        out.write(field)
    }
    return out.toByteArray()
}

fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
