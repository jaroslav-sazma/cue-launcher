package app.cue.launcher.tv.adb

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.util.Base64

val SHA1_DIGEST_INFO = byteArrayOf(
    0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
)

// The key as adbd stores it in adb_keys: mincrypt's RSAPublicKey struct — the modulus length in
// 32-bit words, -1/n[0] mod 2^32, the modulus and R^2 mod n little-endian word by word, the exponent.
fun adbPublicKeyBlob(key: RSAPublicKey): ByteArray {
    val n = key.modulus
    require(n.bitLength() == KEY_BITS) { "adb takes 2048-bit keys only" }
    val word = BigInteger.ONE.shiftLeft(Int.SIZE_BITS)
    val n0inv = n.mod(word).modInverse(word).negate().mod(word)
    val rr = BigInteger.ONE.shiftLeft(KEY_BITS * 2).mod(n)
    val buffer = ByteBuffer.allocate(BLOB_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    buffer.putInt(KEY_WORDS).putInt(n0inv.toInt())
    repeat(KEY_WORDS) { buffer.putInt(n.shiftRight(Int.SIZE_BITS * it).toInt()) }
    repeat(KEY_WORDS) { buffer.putInt(rr.shiftRight(Int.SIZE_BITS * it).toInt()) }
    buffer.putInt(key.publicExponent.intValueExact())
    return buffer.array()
}

// AUTH(RSAPUBLICKEY)'s payload: the blob in Base64, a space, the name adb_keys keeps it under, NUL.
fun adbPublicKeyPayload(blob: ByteArray, name: String): ByteArray =
    (Base64.getEncoder().encodeToString(blob) + " " + name + "\u0000").toByteArray(Charsets.US_ASCII)

// The form the system's "Allow USB debugging?" dialog shows (AdbDebuggingManager.getFingerprints):
// MD5 over the decoded blob, upper-case hex pairs joined by colons.
fun adbFingerprint(blob: ByteArray): String =
    MessageDigest.getInstance("MD5").digest(blob).joinToString(":") { "%02X".format(it.toInt() and BYTE_MASK) }

// A name adb_keys can keep: the line is split at whitespace, so none may get in.
fun adbKeyName(device: String): String {
    val safe = device.map { if (it in '!'..'~') it else '-' }.joinToString("").take(MAX_NAME_CHARS)
    return "cue@" + safe.ifEmpty { "tv" }
}

private const val KEY_BITS = 2048
private const val KEY_WORDS = KEY_BITS / Int.SIZE_BITS
private const val BLOB_BYTES = (2 + KEY_WORDS * 2 + 1) * Int.SIZE_BYTES
private const val BYTE_MASK = 0xFF
private const val MAX_NAME_CHARS = 40
