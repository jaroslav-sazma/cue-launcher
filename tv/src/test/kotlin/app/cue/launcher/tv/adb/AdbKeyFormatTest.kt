package app.cue.launcher.tv.adb

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.util.Base64

class AdbKeyFormatTest {

    @Test
    fun `the public key is mincrypt's struct, byte for byte as adb writes it`() {
        assertArrayEquals(AdbVectors.blob, adbPublicKeyBlob(AdbVectors.publicKey))
    }

    @Test
    fun `the fingerprint is the dialog's MD5 of the blob in colon-separated upper-case pairs`() {
        assertEquals(AdbVectors.fingerprint, adbFingerprint(AdbVectors.blob))
        assertTrue(Regex("([0-9A-F]{2}:){15}[0-9A-F]{2}").matches(adbFingerprint(AdbVectors.blob)))
    }

    @Test
    fun `the token is signed with PKCS#1 v1_5 over the SHA-1 DigestInfo and the token`() {
        assertArrayEquals(AdbVectors.signature, signAdbToken(AdbVectors.privateKey, AdbVectors.token))
    }

    @Test
    fun `AUTH's payload is the blob in Base64, a space, the name and NUL`() {
        val payload = adbPublicKeyPayload(AdbVectors.blob, "cue@test")

        val text = payload.toString(Charsets.US_ASCII)
        assertEquals(Base64.getEncoder().encodeToString(AdbVectors.blob) + " cue@test\u0000", text)
    }

    @Test
    fun `the key's name keeps to what adb_keys can hold`() {
        assertEquals("cue@Smart-TV-Pro", adbKeyName("Smart TV Pro"))
        assertEquals("cue@tv", adbKeyName(""))
        assertEquals("cue@-ari-", adbKeyName("Čari\n"))
    }

    @Test
    fun `adb takes 2048-bit keys only`() {
        val small = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()

        assertThrows<IllegalArgumentException> { adbPublicKeyBlob(small.public as RSAPublicKey) }
    }
}
