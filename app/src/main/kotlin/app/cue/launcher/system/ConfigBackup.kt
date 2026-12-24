package app.cue.launcher.system

import android.util.Log
import app.cue.launcher.data.drawer.HiddenAppRepository
import app.cue.launcher.data.icons.IconOverrideRepository
import app.cue.launcher.data.layout.ComponentRef
import app.cue.launcher.data.layout.LauncherLayoutRepository
import app.cue.launcher.data.reader.ReaderConfig
import app.cue.launcher.data.scenario.AppearanceConfig
import app.cue.launcher.data.scenario.ComponentEntry
import app.cue.launcher.data.scenario.ConfigAppWidget
import app.cue.launcher.data.scenario.DrawerConfig
import app.cue.launcher.data.scenario.LauncherConfig
import app.cue.launcher.data.scenario.PanelEntry
import app.cue.launcher.data.scenario.ReaderCheck
import app.cue.launcher.data.scenario.StaticZoneConfig
import app.cue.launcher.data.scenario.WidgetsConfig
import app.cue.launcher.data.scenario.accentHexOf
import app.cue.launcher.data.scenario.appWidgetsIn
import app.cue.launcher.data.scenario.checkReaderConfig
import app.cue.launcher.data.scenario.componentEntryOf
import app.cue.launcher.data.scenario.componentRefOf
import app.cue.launcher.data.scenario.launcherItemsOf
import app.cue.launcher.data.scenario.staticZoneConfigOf
import app.cue.launcher.data.scenario.widgetKeyOf
import app.cue.launcher.data.settings.LauncherSettings
import app.cue.launcher.data.settings.SettingsRepository
import app.cue.launcher.data.widgets.HostedWidget
import app.cue.launcher.data.widgets.HostedWidgetRepository
import app.cue.launcher.data.widgets.PANEL_WIDGET_ROWS_DEFAULT
import app.cue.launcher.data.widgets.PanelColumnRepository
import app.cue.launcher.data.widgets.PanelLauncherWidget
import app.cue.launcher.data.widgets.WidgetPlacement
import app.cue.launcher.system.widget.WidgetHost
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Suppress("LongParameterList")
@SingleIn(AppScope::class)
@Inject
class ConfigBackup(
    private val layout: LauncherLayoutRepository,
    private val panel: PanelColumnRepository,
    private val hostedWidgets: HostedWidgetRepository,
    private val settings: SettingsRepository,
    private val hiddenApps: HiddenAppRepository,
    private val iconOverrides: IconOverrideRepository,
    private val profiles: UserProfiles,
    private val host: WidgetHost,
    private val reader: ReaderBackupLink,
) {

    suspend fun read(): ConfigExport {
        val stored = settings.settings.first()
        val providers = hostedWidgets.widgets().associate { it.appWidgetId to it.provider }
        val readerPart = readerPartOf(reader.export())
        if (readerPart.failed) Log.w(TAG, "The backup leaves the reader out: it could not be read")
        val config = launcherConfigOf(
            stored = stored,
            staticZone = staticZoneConfigOf(layout.layout(), panel.column(), providers),
            iconOverrides = sortedEntries(iconOverrides.overrides()),
            hiddenApps = sortedEntries(hiddenApps.hidden()),
        )
        return ConfigExport(config.copy(reader = readerPart.config), readerLeftOut = readerPart.failed)
    }

    // The reader first, so a shortcut to it in a dock points to a component that is on by then.
    suspend fun apply(config: LauncherConfig): ConfigRestore = withContext(NonCancellable) {
        restoreInOrder(config.reader, reader) { applyLauncher(config) }
            .also { if (it.reader != ReaderRestore.DONE) Log.w(TAG, "The reader's restore: ${it.reader}") }
    }

    private suspend fun applyLauncher(config: LauncherConfig): ConfigRestore {
        val zone = config.staticZone
        val userSerial = profiles.serialOf(profiles.own)
        val wanted = appWidgetsIn(zone)
        val panelEntries = zone.widgetPanel.widgets.filterIsInstance<PanelEntry.AppWidget>()
            .associateBy { widgetKeyOf(it.appWidgetId) }

        val bound = wanted.mapNotNull { widget -> rebind(widget, userSerial)?.let { widget.key to it } }.toMap()
        val rows = wanted.filter { it.key in bound }.map { widget ->
            val panelEntry = panelEntries[widget.key]
            HostedWidget(
                appWidgetId = bound.getValue(widget.key),
                provider = ComponentRef(widget.packageName, widget.provider, userSerial),
                boundAt = System.currentTimeMillis(),
                position = panelEntry?.position ?: 0,
                placement = if (panelEntry != null) WidgetPlacement.PANEL else WidgetPlacement.HOME,
                heightRows = panelEntry?.rowSpan ?: PANEL_WIDGET_ROWS_DEFAULT,
            )
        }

        val released = hostedWidgets.replacePlaced(rows)
        layout.replaceAll(launcherItemsOf(zone, userSerial, bound))
        panel.replaceLauncherWidgets(
            zone.widgetPanel.widgets.filterIsInstance<PanelEntry.LauncherWidget>()
                .map { entry -> PanelLauncherWidget(widget = entry.widget, position = entry.position) },
        )

        released.forEach(host::deleteAppWidgetId)

        settings.applyConfig(config)
        hiddenApps.replaceAll(config.drawer.hiddenApps.map { componentRefOf(it, userSerial) })
        iconOverrides.replaceAll(config.appearance.iconOverrides.map { componentRefOf(it, userSerial) })

        Log.i(TAG, "Configuration restored: ${rows.size}/${wanted.size} widgets, ${released.size} released")
        return ConfigRestore(widgets = rows.size, skippedWidgets = wanted.size - rows.size)
    }

    private fun rebind(widget: ConfigAppWidget, userSerial: Long): Int? {
        val provider = ComponentRef(widget.packageName, widget.provider, userSerial)
        val appWidgetId = host.allocateAppWidgetId()
        if (host.bindIfAllowed(appWidgetId, provider)) return appWidgetId
        host.deleteAppWidgetId(appWidgetId)
        Log.i(TAG, "Widget $provider from the backup could not be bound")
        return null
    }

    private fun sortedEntries(components: Collection<ComponentRef>): List<ComponentEntry> = components
        .map(::componentEntryOf)
        .sortedWith(compareBy(ComponentEntry::packageName, ComponentEntry::component))

    private companion object {
        const val TAG = "ConfigBackup"
    }
}

data class ConfigRestore(
    val widgets: Int,
    val skippedWidgets: Int,
    val reader: ReaderRestore = ReaderRestore.DONE,
)

enum class ReaderRestore {
    DONE,

    // The reader did not take the file, and stays as it was, its switch included.
    NOT_RESTORED,

    // Its sources and tabs are the file's, but switching it as the file says failed.
    NOT_SWITCHED,
}

data class ConfigExport(val config: LauncherConfig, val readerLeftOut: Boolean)

interface ReaderBackupLink {

    val enabled: StateFlow<Boolean>

    suspend fun export(): ReaderExport

    // False when the reader did not take it: not reached, failed, or no answer in time.
    suspend fun replace(config: ReaderConfig): Boolean

    suspend fun enable()

    suspend fun disable()
}

sealed interface ReaderExport {

    // Off and never run: the backup leaves the reader out, and its restore leaves it alone.
    data object Absent : ReaderExport

    data class Done(val config: ReaderConfig) : ReaderExport

    data object Failed : ReaderExport
}

internal class ReaderPart(val config: ReaderConfig?, val failed: Boolean)

// A part the launcher's own import would refuse would refuse the whole backup, so it is left out.
internal fun readerPartOf(export: ReaderExport): ReaderPart = when (export) {
    ReaderExport.Absent -> ReaderPart(null, failed = false)
    ReaderExport.Failed -> ReaderPart(null, failed = true)
    is ReaderExport.Done -> when (val check = checkReaderConfig(export.config)) {
        is ReaderCheck.Valid -> ReaderPart(check.reader, failed = false)
        is ReaderCheck.Invalid -> ReaderPart(null, failed = true)
    }
}

// Whatever happens to the reader, the rest is restored. A reader that did not take the file is left
// as it was, switched on or off as before; a file without enabled leaves the switch alone.
internal suspend fun restoreInOrder(
    reader: ReaderConfig?,
    link: ReaderBackupLink,
    rest: suspend () -> ConfigRestore,
): ConfigRestore {
    val restored = reader?.let { restoreReader(it, link) } ?: ReaderRestore.DONE
    return rest().copy(reader = restored)
}

@Suppress("TooGenericExceptionCaught", "SwallowedException")
private suspend fun restoreReader(reader: ReaderConfig, link: ReaderBackupLink): ReaderRestore {
    val replaced = try {
        link.replace(reader)
    } catch (_: RuntimeException) {
        false
    }
    if (!replaced) return ReaderRestore.NOT_RESTORED
    return try {
        val on = link.enabled.value
        when (reader.enabled) {
            true -> if (!on) link.enable()
            false -> if (on) link.disable()
            null -> Unit
        }
        ReaderRestore.DONE
    } catch (_: RuntimeException) {
        ReaderRestore.NOT_SWITCHED
    }
}

internal fun launcherConfigOf(
    stored: LauncherSettings,
    staticZone: StaticZoneConfig,
    iconOverrides: List<ComponentEntry>,
    hiddenApps: List<ComponentEntry>,
): LauncherConfig = LauncherConfig(
    staticZone = staticZone,
    appearance = AppearanceConfig(
        iconMode = stored.appearance.iconMode,
        iconOverrides = iconOverrides,
        accent = stored.appearance.accent,
        customAccent = stored.appearance.customAccent?.let(::accentHexOf),
    ),
    drawer = DrawerConfig(
        contacts = stored.drawer.contacts,
        aiRow = stored.drawer.aiRow,
        webRow = stored.drawer.webRow,
        hiddenApps = hiddenApps,
    ),
    gestures = stored.gestures,
    widgets = WidgetsConfig(mediaApp = stored.mediaWidget.app),
)
