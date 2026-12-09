package app.cue.launcher.tv.adb

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAKeyGenParameterSpec

interface AdbKey {
    val publicKey: RSAPublicKey

    // PKCS#1 v1.5 over SHA1_DIGEST_INFO followed by the token itself: adbd verifies it with
    // RSA_verify(NID_sha1, token, …), as if the 20-byte token were a SHA-1 digest.
    fun sign(token: ByteArray): ByteArray
}

interface AdbKeySource {
    // Generated when create allows it and there is none; null when it does not. Throws
    // GeneralSecurityException (or the Keystore's ProviderException) when the Keystore cannot make or
    // open it.
    fun key(create: Boolean): AdbKey?

    // Whatever adbd learned to trust goes with it: a key made after this is a new one to allow. False
    // when there was none.
    fun delete(): Boolean
}

// The key adbd learns to trust once the user ticks "Always allow": RSA 2048 in the Keystore, never
// exportable. The Keystore is per Android user, and only the TV's main profile asks for it.
class KeystoreAdbKeys(private val alias: String = ALIAS) : AdbKeySource {

    private var cached: AdbKey? = null

    @Synchronized
    override fun key(create: Boolean): AdbKey? =
        cached ?: (load() ?: if (create) generate() else null)?.also { cached = it }

    @Synchronized
    override fun delete(): Boolean {
        cached = null
        val store = openStore()
        return store.containsAlias(alias).also { if (it) store.deleteEntry(alias) }
    }

    private fun openStore(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun load(): AdbKey? {
        val entry = openStore().getEntry(alias, null) as? KeyStore.PrivateKeyEntry
        val public = entry?.certificate?.publicKey as? RSAPublicKey
        return if (entry != null && public != null) KeystoreAdbKey(entry.privateKey, public) else null
    }

    private fun generate(): AdbKey {
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, PROVIDER)
        generator.initialize(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(RSAKeyGenParameterSpec(KEY_BITS, RSAKeyGenParameterSpec.F4))
                .setDigests(KeyProperties.DIGEST_NONE)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                .build(),
        )
        val pair = generator.generateKeyPair()
        val public = pair.public as? RSAPublicKey ?: throw GeneralSecurityException("Not an RSA key")
        return KeystoreAdbKey(pair.private, public)
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "cue.tv.adb"
        const val KEY_BITS = 2048
    }
}

private class KeystoreAdbKey(private val private: PrivateKey, override val publicKey: RSAPublicKey) : AdbKey {
    override fun sign(token: ByteArray): ByteArray = signAdbToken(private, token)
}

// NONEwithRSA pads what it is given as PKCS#1 v1.5 and leaves the hashing to the caller, which here
// is the DigestInfo the token stands in for.
fun signAdbToken(key: PrivateKey, token: ByteArray): ByteArray =
    Signature.getInstance("NONEwithRSA").run {
        initSign(key)
        update(SHA1_DIGEST_INFO)
        update(token)
        sign()
    }
