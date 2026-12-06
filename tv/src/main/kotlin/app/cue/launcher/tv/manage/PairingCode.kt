package app.cue.launcher.tv.manage

import app.cue.launcher.system.tvmanage.MANAGE_SECRET_BYTES
import java.security.MessageDigest
import java.security.SecureRandom

// The secret of the code on screen. It exists only between open() and close(), and is single-use:
// the first pairing that completes with it uses it up, and while the page stays open a fresh one
// takes its place for the next phone.
class PairingCode(private val random: SecureRandom = SecureRandom()) {

    private var secret: ByteArray? = null
    private var open = false

    @Synchronized
    fun open() {
        open = true
        replace(fresh())
    }

    @Synchronized
    fun close() {
        open = false
        replace(null)
    }

    @Synchronized
    fun current(): ByteArray? = secret?.copyOf()

    // True for the secret in force, which is then used up.
    @Synchronized
    fun consume(candidate: ByteArray): Boolean {
        val current = secret
        val matches = current != null && MessageDigest.isEqual(current, candidate)
        if (matches) replace(if (open) fresh() else null)
        return matches
    }

    private fun replace(next: ByteArray?) {
        secret?.fill(0)
        secret = next
    }

    private fun fresh(): ByteArray = ByteArray(MANAGE_SECRET_BYTES).also(random::nextBytes)
}

// A full profile is told so before the code is used up, so the code stays on screen for after a
// phone is removed. newPhone is null when the pair key could not be sealed.
@Suppress("ReturnCount") // one answer per way a pairing can end
suspend fun pairPhone(
    code: PairingCode,
    store: ManageStore,
    secret: ByteArray,
    newPhone: suspend () -> PairedPhone?,
): PairResult {
    if (store.current().phones.size >= MAX_PAIRED_PHONES) return PairResult.Full
    if (!code.consume(secret)) return PairResult.Expired
    val phone = newPhone() ?: return PairResult.Failed
    return if (store.addPhone(phone)) PairResult.Paired(phone.id) else PairResult.Full
}
