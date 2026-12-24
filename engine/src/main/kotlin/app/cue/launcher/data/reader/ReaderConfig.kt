package app.cue.launcher.data.reader

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

object ReaderLimits {

    const val MAX_SOURCES = 500

    const val MAX_TABS = 50

    const val TITLE_MAX = 200
}

// enabled is null when the file leaves the switch as it is; the launcher's export always writes it.
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ReaderConfig(
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val enabled: Boolean? = null,
    val feeds: List<ReaderFeedConfig> = emptyList(),
    val tabs: List<ReaderTabConfig> = emptyList(),
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ReaderFeedConfig(
    val url: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val title: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val name: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val siteUrl: String? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ReaderTabConfig(
    val url: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val name: String? = null,
)
