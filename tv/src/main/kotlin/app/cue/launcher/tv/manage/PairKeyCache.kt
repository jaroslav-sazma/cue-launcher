package app.cue.launcher.tv.manage

// The paired phones' keys, opened once when the listener first needs them and wiped with its stop.
// Every change bumps a generation, so a load that a stop, a removal or a pairing overtook is never
// cached: it may hold a removed phone's key or outlive the listener. Such a load still serves the
// one handshake that asked for it, whose check that the phone is still paired stands either way.
class PairKeyCache(private val load: () -> List<Pair<String, ByteArray>>) {

    private val lock = Any()
    private var keys: List<Pair<String, ByteArray>>? = null
    private var generation = 0L

    // Always copies, which the caller wipes.
    fun copies(): List<Pair<String, ByteArray>> {
        val (cached, started) = synchronized(lock) { keys?.copied() to generation }
        if (cached != null) return cached
        val opened = load()
        return synchronized(lock) {
            if (keys == null && generation == started) {
                keys = opened
                opened.copied()
            } else {
                opened
            }
        }
    }

    fun added(pairId: String, key: ByteArray) = synchronized(lock) {
        keys = keys?.plus(pairId to key.copyOf())
        generation++
    }

    fun removed(pairId: String) = synchronized(lock) {
        val (gone, kept) = keys.orEmpty().partition { (id, _) -> id == pairId }
        gone.forEach { (_, key) -> key.fill(0) }
        if (keys != null) keys = kept
        generation++
    }

    fun clear() = synchronized(lock) {
        keys?.forEach { (_, key) -> key.fill(0) }
        keys = null
        generation++
    }

    private fun List<Pair<String, ByteArray>>.copied() = map { (id, key) -> id to key.copyOf() }
}
