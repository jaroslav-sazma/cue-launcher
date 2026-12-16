package app.cue.launcher.tv.settings

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.adb.AdbLinkMemory
import app.cue.launcher.tv.news.CountrySettings
import app.cue.launcher.tv.news.NewsCountries
import app.cue.launcher.tv.news.NewsCountryStore
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

@Serializable
data class TvSettings(
    val accent: Int = TvTokens.Accent.DEFAULT,
    val watchNextDeniedOnce: Boolean = false,
    // Null until the first run writes the default; an empty list is a dock the user emptied.
    val dock: List<String>? = null,
    val newsKey: SealedSecret? = null,
    // Set when the API answered 401 or 403 to the key stored with it; a new key clears it.
    val newsKeyRejected: Boolean = false,
    // Null until the user picks one: the profile's default then applies. NEWS_ALL_GENRES is "all".
    val newsGenre: String? = null,
    // The News row's filter, chosen in its panel: null follows newsGenre, NEWS_ALL_GENRES or a genre.
    val newsFilter: String? = null,
    // The catalogue country chosen in the settings; null follows the TV's own (see catalogCountryOf).
    val newsCountry: String? = null,
    // What the API covers, fetched for the key stored with it (see NewsRun); a new key, or none,
    // clears it.
    val newsCountries: NewsCountries? = null,
    // Home's row of the TV's inputs, which the user turns on.
    val inputsRow: Boolean = false,
    // The scene switched on by hand. It stays stored past its end, which every evaluation checks, so
    // nothing has to run to clear it while the screen is away.
    val manualScene: ManualScene? = null,
    // Counts every change of what the phone edits (TvConfig), whoever made it: a phone's write
    // carries the count it read and is refused once it moved on.
    val configVersion: Long = 0,
    // The switch that brings the helper, work outside the started screen. The user turns it on on the
    // TV itself, past the confirmation that says what it does; a phone never carries it (ConfigCodec),
    // so it counts no configVersion. The home switch is the accessibility service's own state in the
    // system's settings; only the user's Confirm of its disclosure is kept here, as a phone never
    // carries it either, and only while the service stays on: switched off, whoever enables it next
    // is shown the disclosure again.
    val youtubeResume: Boolean = false,
    val homeConsent: Boolean = false,
    // The TV's boot count when the home service last ran with the consent, kept only with it. A
    // connection in the next boot is the TV's start.
    val homeBoot: Int? = null,
    // When the launcher last got through to the TV's adbd, the clock the 7-day authorization timeout
    // of an approved key runs on; deleting the key clears it.
    val adbConnectedAt: Long? = null,
)

// until is null for a scene switched on until it is switched off again.
@Serializable
data class ManualScene(val sceneId: String, val since: Long, val until: Long? = null)

// What the stored key is good for. Stored is not trusted: a key the Keystore can no longer open, or
// one the API turned down, is as good as none and asks to be entered again.
enum class NewsKeyStatus { Unset, Usable, Rejected, Unreadable }

enum class NewsKeySave { Stored, Unchanged, Failed }

// The key as the refresh uses it, with the sealed form it came from, so a rejection marks that one
// and never a key saved meanwhile.
class NewsCredential(val key: String, val sealed: SealedSecret)

const val NEWS_ALL_GENRES = "*"

fun newsKeyStatusOf(sealed: SealedSecret?, rejected: Boolean, open: (SealedSecret) -> String?): NewsKeyStatus = when {
    sealed == null -> NewsKeyStatus.Unset
    rejected -> NewsKeyStatus.Rejected
    open(sealed) == null -> NewsKeyStatus.Unreadable
    else -> NewsKeyStatus.Usable
}

// Opening the key goes through the Keystore, slow on a TV's chip, and the home screen asks at every
// start. Only the sealed form that opened is remembered, never the key: a failure may be the
// Keystore's passing one, so a key that did not open is tried again.
class NewsKeyStatusMemo(private val open: (SealedSecret) -> String?) {

    @Volatile
    private var opened: SealedSecret? = null

    fun statusOf(sealed: SealedSecret?, rejected: Boolean): NewsKeyStatus =
        if (sealed != null && !rejected && sealed == opened) {
            NewsKeyStatus.Usable
        } else {
            newsKeyStatusOf(sealed, rejected, open).also { if (it == NewsKeyStatus.Usable) opened = sealed }
        }
}

// Wrapped so a screen can tell the store not read yet (no StoredDock) from a dock never set up.
data class StoredDock(val packages: List<String>?)

@Suppress("TooManyFunctions") // a writer per setting the profile keeps
@SingleIn(AppScope::class)
@Inject
class TvSettingsRepository(private val store: DataStore<TvSettings>) : NewsCountryStore, AdbLinkMemory {

    val accent: Flow<Int> = store.data.map { it.accent and RGB_MASK }.distinctUntilChanged()

    val watchNextDeniedOnce: Flow<Boolean> = store.data.map { it.watchNextDeniedOnce }.distinctUntilChanged()

    suspend fun setAccent(rgb: Int) {
        store.updateData { it.copy(accent = rgb and RGB_MASK).edited() }
    }

    suspend fun recordWatchNextDenial() {
        store.updateData { it.copy(watchNextDeniedOnce = true) }
    }

    val dock: Flow<StoredDock> = store.data.map { StoredDock(it.dock) }.distinctUntilChanged()

    suspend fun initDock(default: List<String>) {
        store.updateData { if (it.dock == null) it.copy(dock = default).edited() else it }
    }

    // Read, edited and written in one transaction, so a second edit never starts from a list the
    // first one has not stored yet.
    suspend fun updateDock(edit: (List<String>) -> List<String>) {
        store.updateData { it.copy(dock = edit(it.dock.orEmpty())).edited() }
    }

    private val newsKeyMemo = NewsKeyStatusMemo(NewsKeyCipher::open)

    val newsKeyStatus: Flow<NewsKeyStatus> = store.data
        .map { it.newsKey to it.newsKeyRejected }
        .distinctUntilChanged()
        .map { (sealed, rejected) -> newsKeyMemo.statusOf(sealed, rejected) }
        .flowOn(Dispatchers.IO)

    // Null unless there is a key to use.
    suspend fun newsCredential(): NewsCredential? {
        val settings = store.data.first()
        val sealed = settings.newsKey?.takeUnless { settings.newsKeyRejected } ?: return null
        return withContext(Dispatchers.IO) { NewsKeyCipher.open(sealed) }?.let { NewsCredential(it, sealed) }
    }

    // No edit, so the version stays: the key's status reaches a phone in the configuration it reads.
    suspend fun markNewsKeyRejected(sealed: SealedSecret) {
        store.updateData { if (it.newsKey == sealed) it.copy(newsKeyRejected = true) else it }
    }

    // The key stored already is not sealed again: its list of countries stays, and only a rejection
    // is cleared. Failed when the Keystore could not seal a new one; nothing is stored then.
    suspend fun setNewsKey(
        key: String,
        seal: (String) -> SealedSecret? = NewsKeyCipher::seal,
        open: (SealedSecret) -> String? = NewsKeyCipher::open,
    ): NewsKeySave = if (keptAsStored(key, open)) NewsKeySave.Unchanged else storeNewKey(key, seal)

    private suspend fun keptAsStored(key: String, open: (SealedSecret) -> String?): Boolean {
        val current = store.data.first().newsKey
        val same = current != null && withContext(Dispatchers.IO) { open(current) } == key
        return same && store.updateData { if (it.newsKey == current) it.copy(newsKeyRejected = false).edited() else it }
            .newsKey == current
    }

    private suspend fun storeNewKey(key: String, seal: (String) -> SealedSecret?): NewsKeySave {
        val sealed = withContext(Dispatchers.IO) { seal(key) } ?: return NewsKeySave.Failed
        store.updateData { it.copy(newsKey = sealed, newsKeyRejected = false, newsCountries = null).edited() }
        return NewsKeySave.Stored
    }

    suspend fun clearNewsKey() {
        store.updateData { it.copy(newsKey = null, newsKeyRejected = false, newsCountries = null).edited() }
    }

    val newsCountrySettings: Flow<CountrySettings> = store.data
        .map { CountrySettings(it.newsCountry, it.newsCountries) }
        .distinctUntilChanged()

    suspend fun setNewsCountry(country: String?) {
        store.updateData { it.copy(newsCountry = country).edited() }
    }

    override suspend fun newsCountries(): NewsCountries? = store.data.first().newsCountries

    override suspend fun chosenNewsCountry(): String? = store.data.first().newsCountry

    override suspend fun storeNewsCountries(countries: NewsCountries, sealed: SealedSecret) {
        store.updateData { if (it.newsKey == sealed) it.copy(newsCountries = countries) else it }
    }

    override suspend fun dropNewsCountries(sealed: SealedSecret) {
        store.updateData { if (it.newsKey == sealed) it.copy(newsCountries = null) else it }
    }

    val inputsRow: Flow<Boolean> = store.data.map { it.inputsRow }.distinctUntilChanged()

    suspend fun setInputsRow(on: Boolean) {
        store.updateData { it.copy(inputsRow = on).edited() }
    }

    val youtubeResume: Flow<Boolean> = store.data.map { it.youtubeResume }.distinctUntilChanged()

    suspend fun setYoutubeResume(on: Boolean) {
        store.updateData { it.copy(youtubeResume = on) }
    }

    val homeConsent: Flow<Boolean> = store.data.map { it.homeConsent }.distinctUntilChanged()

    suspend fun recordHomeConsent() {
        store.updateData { it.copy(homeConsent = true) }
    }

    suspend fun clearHomeConsent() {
        store.updateData { it.copy(homeConsent = false, homeBoot = null) }
    }

    // The boot the home service last connected in, replaced by current; null without the consent,
    // which keeps none.
    suspend fun swapHomeBoot(current: Int): Int? {
        var previous: Int? = null
        store.updateData { stored ->
            previous = stored.homeBoot.takeIf { stored.homeConsent }
            if (stored.homeConsent && stored.homeBoot != current) stored.copy(homeBoot = current) else stored
        }
        return previous
    }

    override suspend fun adbConnectedAt(): Long? = store.data.first().adbConnectedAt

    override suspend fun recordAdbConnected(atMillis: Long) {
        store.updateData { it.copy(adbConnectedAt = atMillis) }
    }

    override suspend fun forgetAdbConnected() {
        store.updateData { it.copy(adbConnectedAt = null) }
    }

    val newsGenre: Flow<String?> = store.data.map { it.newsGenre }.distinctUntilChanged()

    // A new default drops the row's own filter, so the row shows the default chosen.
    suspend fun setNewsGenre(genre: String?) {
        store.updateData { it.copy(newsGenre = genre, newsFilter = null).edited() }
    }

    val newsFilter: Flow<String?> = store.data.map { it.newsFilter }.distinctUntilChanged()

    suspend fun setNewsFilter(choice: String?) {
        store.updateData { it.copy(newsFilter = choice) }
    }

    val manualScene: Flow<ManualScene?> = store.data.map { it.manualScene }.distinctUntilChanged()

    // One scene at a time: switching another one on replaces it.
    suspend fun setManualScene(scene: ManualScene) {
        store.updateData { it.copy(manualScene = scene) }
    }

    suspend fun clearManualScene(sceneId: String) {
        store.updateData { if (it.manualScene?.sceneId == sceneId) it.copy(manualScene = null) else it }
    }

    suspend fun current(): TvSettings = store.data.first()

    suspend fun bumpConfigVersion() {
        store.updateData { it.edited() }
    }

    // edit runs inside the store's transaction, and only while the count is still the one the writer
    // read; null when it has moved on.
    suspend fun commitConfig(ifVersion: Long, edit: (TvSettings) -> TvSettings): TvSettings? {
        var conflict = false
        val written = store.updateData { current ->
            if (current.configVersion != ifVersion) {
                conflict = true
                current
            } else {
                edit(current).copy(configVersion = ifVersion + 1)
            }
        }
        return written.takeUnless { conflict }
    }
}

private fun TvSettings.edited(): TvSettings = copy(configVersion = configVersion + 1)

internal object TvSettingsSerializer : Serializer<TvSettings> {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    override val defaultValue: TvSettings = TvSettings()

    override suspend fun readFrom(input: InputStream): TvSettings =
        try {
            json.decodeFromString<TvSettings>(input.readBytes().decodeToString())
        } catch (cause: SerializationException) {
            throw CorruptionException("Could not read the TV settings", cause)
        }

    override suspend fun writeTo(t: TvSettings, output: OutputStream) {
        output.write(json.encodeToString(t).encodeToByteArray())
    }
}

private const val RGB_MASK = 0xFFFFFF
