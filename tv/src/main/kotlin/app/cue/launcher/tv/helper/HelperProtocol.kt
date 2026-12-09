package app.cue.launcher.tv.helper

// What the launcher and the helper it starts say to each other: the helper's hello through the
// launcher's provider, the launcher's calls on the binder that hello hands over. A change to anything
// both sides read raises VERSION; a launcher that meets a helper of another protocol or another build
// has it replaced, so the two never have to understand an older counterpart.
internal object HelperProtocol {
    const val VERSION = 2

    const val DESCRIPTOR = "app.cue.launcher.tv.helper.Helper"

    // Transaction codes on the helper's binder, from IBinder.FIRST_CALL_TRANSACTION on.
    const val STOP = 2
    const val SET_FEATURES = 3

    fun ours(code: Int): Boolean = code == STOP || code == SET_FEATURES

    const val REPLY_DONE = 1

    const val METHOD_HELLO = "hello"

    // A video's last state, once it changed, paused or ended (design §5.1).
    const val METHOD_YOUTUBE = "youtube"

    // The target's sessions show videos, but its log names none (design §4.7, M11).
    const val METHOD_YOUTUBE_SILENT = "youtubeSilent"

    // The profile's media sessions cannot be read on this TV (the hidden API failed).
    const val METHOD_YOUTUBE_UNREADABLE = "youtubeUnreadable"

    const val KEY_VIDEO_ID = "id"
    const val KEY_TITLE = "title"
    const val KEY_CHANNEL = "channel"
    const val KEY_POSITION = "positionMs"
    const val KEY_DURATION = "durationMs"
    const val KEY_AT = "atMillis"

    const val YOUTUBE_PACKAGE = "com.google.android.youtube.tv"

    const val KEY_BINDER = "binder"
    const val KEY_VERSION_CODE = "versionCode"
    const val KEY_PROTOCOL = "protocol"
    const val KEY_STAMP = "stamp"

    const val KEY_STATUS = "status"
    const val KEY_FEATURES = "features"
    const val KEY_TOKEN = "token"

    const val STATUS_ATTACHED = "attached"
    const val STATUS_REPLACED = "replaced"

    const val MAIN_USER = 0
    private const val PER_USER_RANGE = 100_000

    fun userOf(uid: Int): Int = uid / PER_USER_RANGE

    fun appIdOf(uid: Int): Int = uid % PER_USER_RANGE

    fun uidOf(user: Int, appId: Int): Int = user * PER_USER_RANGE + appId

    fun lockName(packageName: String): String = "$packageName.helper"

    fun authority(packageName: String): String = "$packageName.helper"
}

// The build a helper comes from; the stamp is the package's last update, so even a rebuild with the
// same version code replaces a helper still running the APK it replaced.
internal data class HelperIdentity(val protocol: Int, val versionCode: Long, val stamp: Long)

// What one profile has switched on, as the helper keeps it: YouTube alone, since the home switch is
// the accessibility service's and needs no helper.
@JvmInline
value class HelperFeatures(val bits: Int) {
    val keepRunning: Boolean get() = youtube

    val youtube: Boolean get() = bits and YOUTUBE != 0

    companion object {
        const val YOUTUBE = 1
        private const val ALL = YOUTUBE

        val NONE = HelperFeatures(0)

        fun of(youtube: Boolean?): HelperFeatures = HelperFeatures(if (youtube == true) YOUTUBE else 0)

        fun validOrNull(bits: Int): HelperFeatures? = HelperFeatures(bits).takeIf { bits and ALL.inv() == 0 }
    }
}
