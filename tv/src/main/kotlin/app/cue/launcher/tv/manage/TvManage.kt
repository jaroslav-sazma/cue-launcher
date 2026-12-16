package app.cue.launcher.tv.manage

import android.app.Application
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import app.cue.launcher.data.scenario.accentHexOf
import app.cue.launcher.system.tvmanage.ChannelCandidate
import app.cue.launcher.system.tvmanage.ChannelKind
import app.cue.launcher.system.tvmanage.LocalAddress
import app.cue.launcher.system.tvmanage.MANAGE_PROTOCOL_VERSION
import app.cue.launcher.system.tvmanage.PAIR_KEY_BYTES
import app.cue.launcher.system.tvmanage.PairingOffer
import app.cue.launcher.tv.BuildConfig
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.news.CountrySettings
import app.cue.launcher.tv.news.NewsScheduler
import app.cue.launcher.tv.news.code
import app.cue.launcher.tv.news.genreNameRes
import app.cue.launcher.tv.news.knownGenreIds
import app.cue.launcher.tv.news.newsCatalogOf
import app.cue.launcher.tv.news.systemTvCountry
import app.cue.launcher.tv.settings.KeystoreCipher
import app.cue.launcher.tv.settings.TvSettingsRepository
import app.cue.launcher.tv.system.isKidProfile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.SocketException
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

// What the code page shows: the code while one is offered, or why none is.
sealed interface PairingView {
    data object Starting : PairingView

    data object NoNetwork : PairingView

    data class Offered(val offer: PairingOffer) : PairingView
}

// Whether the code page asks for the parent PIN first, and what it then has to do.
data class PinGateView(val wanted: Boolean, val hasPin: Boolean, val pinOff: Boolean, val kid: Boolean)

// Management from the phone (docs/tv-config-protocol.md). Nothing here runs on its own: the home
// screen starts the listener on its start, and only while a phone is paired or the code page is
// open, and stops it on its stop (ManageEffect); the code's secret exists only while that page is
// open and started (ManagePage). The pair keys are opened from the Keystore when the listener first
// needs them and wiped with its stop.
@Suppress("TooManyFunctions") // the page's, the listener's and the connections' side of one feature
@SingleIn(AppScope::class)
@Inject
class TvManage(
    private val application: Application,
    private val store: ManageStore,
    private val settings: TvSettingsRepository,
    override val config: TvConfig,
) : ManageHost {

    private val random = SecureRandom()
    private val pairCipher = KeystoreCipher(alias = "cue.tv.manage.pairs", tag = TAG)
    private val pinGate = PinGate(KeystorePinMac::mac, SystemClock::elapsedRealtime)
    private val server = ManageServer(this, ::onBound)
    private val nsd by lazy { application.getSystemService(NsdManager::class.java) }
    private val direct = Executor(Runnable::run)

    // The page's side runs here rather than on the main thread: the network's address and the debug
    // build's file. Its one thread ends a second after its last task.
    private val worker = ThreadPoolExecutor(0, 1, 1, TimeUnit.SECONDS, LinkedBlockingQueue()) { task ->
        Thread(task, "$TAG-w").apply { isDaemon = true }
    }

    private val code = PairingCode(random)
    private val lock = Any()
    private var port: Int? = null
    private val keys = PairKeyCache(::openPairKeys)
    private var advertised: NsdManager.RegistrationListener? = null

    private val pairingOpen = MutableStateFlow(false)
    private val view = MutableStateFlow<PairingView>(PairingView.Starting)
    private val pairedNames = MutableSharedFlow<String>(extraBufferCapacity = 1)

    val phones: Flow<List<PairedPhone>> = store.phones

    val pairing: StateFlow<PairingView> = view.asStateFlow()

    // A phone that paired while the code was on screen, by its name.
    val paired: SharedFlow<String> = pairedNames.asSharedFlow()

    // The listener is wanted while a phone may connect: one is paired, or the code is on screen.
    val wanted: Flow<Boolean> = combine(store.phones.map { it.isNotEmpty() }, pairingOpen) { any, open -> any || open }
        .distinctUntilChanged()

    val pinGateView: Flow<PinGateView> = store.state
        .map { state ->
            val kid = application.isKidProfile()
            PinGateView(pinGate.wanted(kid, state), state.pin != null, state.pinOff, kid)
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    fun start() {
        server.start { runCatching { runBlocking { store.current().port } }.getOrNull() }
    }

    fun stop() {
        server.stop()
        keys.clear()
    }

    fun openPairing() {
        code.open()
        pairingOpen.value = true
        worker.execute(::publish)
    }

    fun closePairing() {
        code.close()
        pairingOpen.value = false
        worker.execute(::publish)
    }

    suspend fun removePhone(id: String) = removePairedPhone(id, store, keys, server::drop)

    suspend fun createPin(pin: String): Boolean {
        val stored = withContext(Dispatchers.IO) { pinGate.create(pin) } ?: return false
        store.update { it.copy(pin = stored, pinFailures = 0, pinLockStart = 0, pinLockMillis = 0) }
        return true
    }

    suspend fun checkPin(pin: String): PinCheck {
        val state = store.current()
        val check = withContext(Dispatchers.IO) { pinGate.check(state, pin) }
        store.update { pinGate.after(it, check) }
        return check
    }

    suspend fun setPinOff(off: Boolean) {
        store.update { it.copy(pinOff = off) }
    }

    // Copies, which the handshake wipes once it is done with them.
    override fun candidates(): List<ChannelCandidate> {
        val paired = keys.copies().map { (id, key) -> ChannelCandidate(ChannelKind.Session, key, id) }
        return paired + listOfNotNull(code.current()?.let { ChannelCandidate(ChannelKind.Pairing, it, null) })
    }

    override fun isPaired(pairId: String): Boolean =
        runCatching { runBlocking { store.current().phones.any { it.id == pairId } } }.getOrDefault(false)

    override fun identity(): TvIdentity {
        val kid = application.isKidProfile()
        val serial = application.getSystemService(UserManager::class.java)
            ?.getSerialNumberForUser(Process.myUserHandle()) ?: 0L
        val profile = when {
            kid -> application.getString(R.string.tv_manage_profile_kid)
            serial == 0L -> application.getString(R.string.tv_manage_profile_main)
            else -> application.getString(R.string.tv_manage_profile_other, serial)
        }
        val tvName = Settings.Global.getString(application.contentResolver, Settings.Global.DEVICE_NAME)
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL
        return TvIdentity(tvName, profile, kid)
    }

    override suspend fun pair(secret: ByteArray, pairKey: ByteArray, name: String): PairResult {
        val result = pairPhone(code, store, secret) {
            val id = ByteArray(PAIR_ID_BYTES).also(random::nextBytes).toHexString()
            withContext(Dispatchers.IO) { pairCipher.seal(Base64.getEncoder().encodeToString(pairKey)) }
                ?.let { PairedPhone(id, name, it, System.currentTimeMillis()) }
        }
        worker.execute(::publish)
        if (result is PairResult.Paired) {
            keys.added(result.pairId, pairKey)
            pairedNames.tryEmit(name)
        }
        return result
    }

    override suspend fun unpair(pairId: String) {
        removePhone(pairId)
    }

    override suspend fun state(): JsonObject {
        val identity = identity()
        val current = settings.current()
        val tvCountry = systemTvCountry(application)
        val catalog = newsCatalogOf(CountrySettings(current.newsCountry, current.newsCountries), tvCountry)
        val (count, digest) = config.sceneDigest()
        val inventory = withContext(Dispatchers.IO) { application.appInventory() }
        return buildJsonObject {
            put("type", "state")
            put("v", MANAGE_PROTOCOL_VERSION)
            put("configVersion", current.configVersion)
            put("tv", identity.tvName)
            putJsonObject("profile") {
                put("name", identity.profileName)
                put("kid", identity.kid)
            }
            putJsonObject("launcher") {
                put("version", BuildConfig.VERSION_NAME)
                put("code", BuildConfig.VERSION_CODE)
            }
            put("apps", JsonArray(inventory.map(::appJson)))
            put("genres", JsonArray(knownGenreIds.map(::genreJson)))
            put("accents", JsonArray(TvTokens.Accent.PALETTE.map { JsonPrimitive(accentHexOf(it)) }))
            putJsonObject("country") {
                put("chosen", current.newsCountry)
                put("tv", tvCountry)
                put("applied", catalog.resolution.code)
                put("supported", catalog.supported?.sorted()?.map(::JsonPrimitive)?.let(::JsonArray) ?: JsonNull)
            }
            putJsonObject("scenes") {
                put("count", count)
                put("digest", digest)
                put("manual", current.manualScene?.let { manual ->
                    buildJsonObject {
                        put("id", manual.sceneId)
                        put("until", manual.until)
                    }
                } ?: JsonNull)
            }
        }
    }

    private fun appJson(app: InstalledApp) = buildJsonObject {
        put("package", app.packageName)
        put("label", app.label)
        put("banner", app.hasBanner)
    }

    private fun genreJson(id: String) = buildJsonObject {
        put("id", id)
        put("name", genreNameRes(id)?.let(application::getString) ?: id)
    }

    private fun openPairKeys(): List<Pair<String, ByteArray>> =
        runBlocking { store.current().phones }.mapNotNull { phone ->
            pairCipher.open(phone.key)
                ?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
                ?.takeIf { it.size == PAIR_KEY_BYTES }
                ?.let { phone.id to it }
        }

    private fun onBound(bound: Int?) {
        synchronized(lock) { port = bound }
        if (bound != null) {
            val _ = runCatching { runBlocking { store.rememberPort(bound) } }
            advertise(bound)
        } else {
            withdraw()
        }
        publish()
    }

    // The service only says where to look: whoever answers there still has to open the first record.
    private fun advertise(bound: Int) {
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                Log.i(TAG, "Advertised as ${info.serviceName}")
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {
                Log.w(TAG, "Not advertised ($code)")
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit

            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) = Unit
        }
        val info = NsdServiceInfo().apply {
            serviceName = identity().tvName
            serviceType = SERVICE_TYPE
            port = bound
            setAttribute("v", MANAGE_PROTOCOL_VERSION.toString())
        }
        val previous = synchronized(lock) { advertised.also { advertised = listener } }
        val _ = previous?.let { runCatching { nsd?.unregisterService(it) } }
        runCatching { nsd?.registerService(info, NsdManager.PROTOCOL_DNS_SD, direct, listener) }
            .onFailure { Log.w(TAG, "Not advertised (${it.javaClass.simpleName})") }
    }

    private fun withdraw() {
        val listener = synchronized(lock) { advertised.also { advertised = null } } ?: return
        val _ = runCatching { nsd?.unregisterService(listener) }
    }

    private fun publish() {
        val secret = code.current()
        val bound = synchronized(lock) { port }
        val next = when {
            secret == null || bound == null -> PairingView.Starting
            else -> lanAddress()?.let { host ->
                val identity = identity()
                PairingView.Offered(PairingOffer(host, bound, secret, identity.tvName, identity.profileName))
            } ?: PairingView.NoNetwork
        }
        view.value = next
        publishPairingForDebug(application, (next as? PairingView.Offered)?.offer?.toUri())
    }

    private companion object {
        const val TAG = "CueTvManage"
        const val SERVICE_TYPE = "_cuetv._tcp"
        const val PAIR_ID_BYTES = 8
    }
}

// Trap: the store before the drop — ManageConnection.run tags first and reads the store second. All
// three run even for a caller cancelled meanwhile: the store's write lands either way, and a removal
// without the drop leaves the phone's open session answering until its idle timeout.
internal suspend fun removePairedPhone(id: String, store: ManageStore, keys: PairKeyCache, drop: (String) -> Unit) =
    withContext(NonCancellable) {
        store.removePhone(id)
        keys.removed(id)
        drop(id)
    }

// The TV's address on its network, for the code. A site-local IPv4 address first, as a home network
// hands out; the phone finds the TV again through the advertised service when it changes. Only one
// the phone takes (LocalAddress), so without one the page says there is no network.
private fun lanAddress(): String? = try {
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback && !it.isVirtual }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .filter { LocalAddress.isLocal(it.address) }
        .sortedByDescending { it.isSiteLocalAddress }
        .firstOrNull()
        ?.hostAddress
} catch (_: SocketException) {
    null
}

class SchedulerFollowUp(private val scheduler: NewsScheduler) : NewsFollowUp {
    override fun hold() = scheduler.holdCatchUp()

    override fun keyStored() {
        scheduler.ensureDaily()
        scheduler.refreshNow()
    }

    override fun keyRemoved() = scheduler.cancel()

    override fun countryChanged() = scheduler.refreshNow()
}
