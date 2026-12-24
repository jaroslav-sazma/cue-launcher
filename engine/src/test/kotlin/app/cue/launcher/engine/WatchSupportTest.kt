package app.cue.launcher.engine

import app.cue.launcher.data.scenario.AppProfile
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.ConditionMatch
import app.cue.launcher.data.scenario.ConditionType
import app.cue.launcher.data.scenario.EndEvent
import app.cue.launcher.data.scenario.LauncherWidgetType
import app.cue.launcher.data.scenario.RingerModeState
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.Surface
import app.cue.launcher.data.scenario.SystemActionType
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TemplateLayout
import app.cue.launcher.data.scenario.TileContent
import app.cue.launcher.data.scenario.TileSize
import app.cue.launcher.data.scenario.WifiMode
import app.cue.launcher.data.scenario.withNegate
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WatchSupportTest {

    @Test
    fun `every condition has its signal`() {
        val expected = mapOf(
            ConditionType.TIME_WINDOW to WatchSignal.PREDICTABLE,
            ConditionType.CALENDAR_EVENT to WatchSignal.PREDICTABLE,
            ConditionType.BT_CONNECTED to WatchSignal.SIGNALLED,
            ConditionType.MAC_NEARBY to WatchSignal.SIGNALLED,
            ConditionType.MAC_LOCKED to WatchSignal.SIGNALLED,
            // No background signal: the power broadcasts are not manifest-receivable since API 26.
            ConditionType.CHARGING to WatchSignal.UNSIGNALLED,
            // The vault's session ends silently at its limit and with the process.
            ConditionType.VAULT_UNLOCKED to WatchSignal.UNSIGNALLED,
            ConditionType.RINGER_MODE to WatchSignal.UNSIGNALLED,
            ConditionType.WIFI to WatchSignal.UNSIGNALLED,
            ConditionType.AUDIO_OUTPUT to WatchSignal.UNSIGNALLED,
            ConditionType.MEDIA_PLAYING to WatchSignal.UNSIGNALLED,
            ConditionType.HA_STATE to WatchSignal.UNSIGNALLED,
        ) + ConditionType.entries.filter { it.isInstant }.associateWith { WatchSignal.EVENT }

        assertEquals(ConditionType.entries.toSet(), expected.keys)
        ConditionType.entries.forEach { type ->
            assertEquals(expected[type], watchSignal(sample(type)), type.jsonName)
        }
    }

    @Test
    fun `of the ringer modes only Do Not Disturb is signalled`() {
        RingerModeState.entries.forEach { mode ->
            val expected = if (mode == RingerModeState.DND) WatchSignal.SIGNALLED else WatchSignal.UNSIGNALLED
            assertEquals(expected, watchSignal(Condition.RingerMode(mode)), mode.name)
            assertEquals(expected, watchSignal(Condition.RingerMode(mode, negate = true)), mode.name)
        }
    }

    // A state allowed on the watch as signalled, with nothing to wake the phone at its change, would
    // leave the watch showing what no longer holds.
    @Test
    fun `every signalled state has a wake, unless the Mac bridge's window reports it`() {
        val samples = stateTypes.map { it to sample(it) } +
            RingerModeState.entries.map { ConditionType.RINGER_MODE to Condition.RingerMode(it) }
        samples.forEach { (type, condition) ->
            val state = condition as Condition.StateCondition
            listOf(state, state.withNegate(true)).forEach { variant ->
                val wake = watchWakeOf(variant)
                if (watchSignal(variant) == WatchSignal.SIGNALLED) {
                    assertTrue(wake != null || type in BRIDGE_SIGNALLED, "nothing wakes the phone for $variant")
                }
                val armed = watchWakes(listOf(onWatch(watchScenario(listOf(variant)))))
                assertEquals(setOfNotNull(wake), armed, "$variant")
            }
        }
    }

    @Test
    fun `every state but an unsignalled one may start and hold a watch scenario`() {
        stateTypes.forEach { type ->
            val alone = watchScenario(listOf(sample(type)))
            val anyOfTwo = watchScenario(listOf(sample(type), Condition.HaEvent("doorbell")), ConditionMatch.ANY)
            val expected = if (type in UNSIGNALLED) listOf(WatchBlock.UnsignalledState(type)) else emptyList()

            assertEquals(expected, watchSupport(alone), "${type.jsonName} alone")
            assertEquals(expected, watchSupport(anyOfTwo), "${type.jsonName} under any")
        }
    }

    @Test
    fun `an unsignalled state may gate one event whose tile ends within fifteen minutes`() {
        val soon = listOf(
            Condition.HaEvent("doorbell"),
            Condition.HaEvent("doorbell", durationSec = 900),
            Condition.HaEvent("doorbell", durationSec = 600, until = EndEvent.HaEvent("door_closed")),
            Condition.HaEvent("doorbell", durationSec = 300, until = EndEvent.AtTime("18:00")),
            Condition.TimeInstant("07:00", until = EndEvent.AtTime("07:15")),
        )
        val late = listOf(
            Condition.HaEvent("doorbell", durationSec = 901),
            Condition.HaEvent("doorbell", until = EndEvent.AtTime("18:00")),
            Condition.NotificationFrom("com.example", until = EndEvent.Notification("com.example")),
            Condition.TimeInstant("07:00", until = EndEvent.AtTime("07:16")),
            // On the days it does not fire the end is a day later.
            Condition.TimeInstant("07:00", days = listOf(1), until = EndEvent.AtTime("07:10", days = listOf(2))),
        )
        stateTypes.filter { it in UNSIGNALLED }.forEach { type ->
            soon.forEach { event ->
                assertEquals(NONE, watchSupport(watchScenario(listOf(sample(type), event))), "$type $event")
            }
            late.forEach { event ->
                assertEquals(
                    listOf(WatchBlock.UnsignalledGateTooLong(type)),
                    watchSupport(watchScenario(listOf(sample(type), event))),
                    "$type $event",
                )
            }
        }
    }

    @Test
    fun `the longest a tile shows is known from the trigger alone`() {
        assertEquals(60_000L, longestShowMillis(Condition.HaEvent("doorbell")))
        assertEquals(120_000L, longestShowMillis(Condition.HaEvent("doorbell", durationSec = 120)))
        // An end that could never arrive falls back to the countdown.
        assertEquals(60_000L, longestShowMillis(Condition.HaEvent("doorbell", until = EndEvent.Notification(" "))))
        assertEquals(null, longestShowMillis(Condition.HaEvent("doorbell", until = EndEvent.Alarm)))
        assertEquals(15 * 60_000L, longestShowMillis(Condition.TimeInstant("23:50", until = EndEvent.AtTime("00:05"))))
        assertTrue(endsWithinGateLimit(Condition.TimeInstant("23:50", until = EndEvent.AtTime("00:05"))))
        assertFalse(endsWithinGateLimit(Condition.HaEvent("doorbell", until = EndEvent.AtTime("00:05"))))
    }

    @Test
    fun `signalled and predictable states gate an event with any end`() {
        val endless = Condition.HaEvent("doorbell", until = EndEvent.HaEvent("door_closed"))
        stateTypes.filterNot { it in UNSIGNALLED }.forEach { type ->
            assertEquals(NONE, watchSupport(watchScenario(listOf(sample(type), endless))), type.jsonName)
        }
    }

    @Test
    fun `every event alone goes to the watch`() {
        ConditionType.entries.filter { it.isInstant }.forEach { type ->
            assertEquals(emptyList<WatchBlock>(), watchSupport(watchScenario(listOf(sample(type)))), type.jsonName)
        }
    }

    @Test
    fun `static content goes to the watch`() {
        assertEquals(emptyList<WatchBlock>(), watchSupport(watchScenario(emptyList())))
    }

    @Test
    fun `only a template goes to the watch`() {
        val calendar = watchScenario(emptyList()).copy(
            size = TileSize.HERO_4X2,
            content = TileContent.LauncherWidget(LauncherWidgetType.CALENDAR),
        )
        val widget = watchScenario(emptyList()).copy(
            content = TileContent.AppWidget(packageName = "com.example", provider = "Clock", appWidgetId = "8"),
        )

        assertEquals(listOf(WatchBlock.LauncherWidget), watchSupport(calendar))
        assertEquals(listOf(WatchBlock.AppWidget), watchSupport(widget))
    }

    @Test
    fun `a large tile without content yet is named by its size`() {
        val large = watchBlocks(ConditionMatch.ALL, emptyList(), TileSize.HERO_4X2, null)

        assertEquals(listOf(WatchBlock.LargeTile), large)
        assertEquals(NONE, watchBlocks(ConditionMatch.ALL, emptyList(), TileSize.GRID_2X2, null))
        assertEquals(NONE, watchBlocks(ConditionMatch.ALL, emptyList(), null, null))
    }

    @Test
    fun `a live Home Assistant state in a text goes to the watch, as does a value the event brings`() {
        val live = template(text = "Boiler {ha:sensor.boiler_temperature}")
        val fromEvent = template(text = "Ready in {ha:remaining}")
        val fromNotification = template(text = "Code {notif:code}")

        assertEquals(emptyList<WatchBlock>(), watchSupport(watchScenario(emptyList(), content = live)))
        assertEquals(emptyList<WatchBlock>(), watchSupport(watchScenario(emptyList(), content = fromEvent)))
        assertEquals(emptyList<WatchBlock>(), watchSupport(watchScenario(emptyList(), content = fromNotification)))
    }

    @Test
    fun `a button that unlocks the vault keeps it off the watch, one that toggles it does not`() {
        val unlock = template(actions = listOf(TapAction.App("com.example"), system(SystemActionType.VAULT_UNLOCK)))
        val toggle = template(actions = listOf(system(SystemActionType.VAULT_TOGGLE)))

        assertEquals(listOf(WatchBlock.VaultUnlock), watchSupport(watchScenario(emptyList(), content = unlock)))
        assertEquals(emptyList<WatchBlock>(), watchSupport(watchScenario(emptyList(), content = toggle)))
    }

    @Test
    fun `every reason is named once`() {
        val scenario = watchScenario(
            listOf(Condition.Wifi(WifiMode.ANY), Condition.Wifi(WifiMode.ANY, negate = true), Condition.AudioOutput()),
        )

        assertEquals(
            listOf(
                WatchBlock.UnsignalledState(ConditionType.WIFI),
                WatchBlock.UnsignalledState(ConditionType.AUDIO_OUTPUT),
            ),
            watchSupport(scenario),
        )
    }

    @Test
    fun `every system action has its place`() {
        val onPhone = setOf(
            SystemActionType.RINGER_SILENT,
            SystemActionType.RINGER_VIBRATE,
            SystemActionType.RINGER_NORMAL,
            SystemActionType.DND_ON,
            SystemActionType.DND_OFF,
            SystemActionType.FLASHLIGHT,
            SystemActionType.MAC_LOCK,
            SystemActionType.VAULT_LOCK,
            SystemActionType.VAULT_TOGGLE,
        )
        val onScreen = setOf(
            SystemActionType.REMEMBER_PLACE,
            SystemActionType.TV_REMOTE,
            SystemActionType.PANEL_VOLUME,
            SystemActionType.PANEL_INTERNET,
            SystemActionType.PANEL_WIFI,
            SystemActionType.PANEL_NFC,
            SystemActionType.OPEN_SETTINGS,
            SystemActionType.OPEN_READER,
        )
        SystemActionType.entries.forEach { type ->
            val expected = when (type) {
                in onPhone -> WatchRun.ON_PHONE
                in onScreen -> WatchRun.PHONE_SCREEN
                SystemActionType.SHOW_PLACE -> WatchRun.WATCH_FIRST
                else -> WatchRun.NEVER
            }
            assertEquals(expected, watchRun(system(type)), type.jsonName)
        }
        assertEquals(WatchRun.NEVER, watchRun(system(SystemActionType.VAULT_UNLOCK)))
    }

    @Test
    fun `the watch reads the place when the rest of the item runs on the phone without its screen`() {
        val remember = system(SystemActionType.REMEMBER_PLACE)
        val gate = TapAction.HaAction("cover.open_cover", "cover.gate", confirm = true)

        assertTrue(watchReadsPlace(listOf(remember)))
        assertTrue(watchReadsPlace(listOf(remember, system(SystemActionType.DND_OFF))))
        assertFalse(watchReadsPlace(listOf(remember, system(SystemActionType.OPEN_SETTINGS))))
        assertFalse(watchReadsPlace(listOf(remember, TapAction.App("com.example"))))
        assertFalse(watchReadsPlace(listOf(remember, gate))) { "a confirmation stays with the phone's path" }
        assertFalse(watchReadsPlace(listOf(system(SystemActionType.FLASHLIGHT))))
        assertFalse(watchReadsPlace(emptyList()))
    }

    @Test
    fun `every other action has its place`() {
        assertEquals(WatchRun.WATCH_FIRST, watchRun(TapAction.App("com.example")))
        assertEquals(WatchRun.PHONE_SCREEN, watchRun(TapAction.App("com.example", AppProfile.WORK)))
        assertEquals(WatchRun.WATCH_FIRST, watchRun(TapAction.DeepLink("geo:0,0?q=Home")))
        assertEquals(WatchRun.PHONE_SCREEN, watchRun(TapAction.Shortcut("com.example", "compose")))
        assertEquals(WatchRun.PHONE_SCREEN, watchRun(TapAction.Capability("com.example", "pay")))
        assertEquals(WatchRun.PHONE_SCREEN, watchRun(TapAction.ActivityLaunch("com.example", "com.example.Main")))
        assertEquals(WatchRun.ON_PHONE, watchRun(TapAction.HaAction("light.toggle", "light.hall")))
    }

    @Test
    fun `several actions run on the phone, on its screen when any of them opens something`() {
        val ha = TapAction.HaAction("light.toggle", "light.hall")
        val link = TapAction.DeepLink("https://example.com")

        assertEquals(WatchRun.ON_PHONE, watchRun(listOf(ha, system(SystemActionType.DND_ON))))
        assertEquals(WatchRun.PHONE_SCREEN, watchRun(listOf(ha, link)))
        assertEquals(WatchRun.WATCH_FIRST, watchRun(listOf(link)))
        assertEquals(WatchRun.NEVER, watchRun(listOf(ha, system(SystemActionType.VAULT_UNLOCK))))
    }

    @Test
    fun `a Home Assistant action that asks to confirm is protected`() {
        val data = JsonObject(emptyMap())
        assertTrue(watchProtected(TapAction.HaAction("lock.open", "lock.front_door", data, confirm = true)))
        assertFalse(watchProtected(TapAction.HaAction("lock.open", "lock.front_door")))
        assertFalse(watchProtected(system(SystemActionType.MAC_LOCK)))
    }

    @Test
    fun `a wake is armed for each signalled state a watch scenario reads, the Mac's aside`() {
        val car = onWatch(watchScenario(listOf(Condition.BtConnected("AA:BB:CC:DD:EE:FF"))))
        val quiet = onWatch(watchScenario(listOf(Condition.RingerMode(RingerModeState.DND))))
        val meeting = onWatch(watchScenario(listOf(Condition.CalendarEvent())))
        val mac = onWatch(watchScenario(listOf(Condition.MacNearby())))

        assertEquals(
            setOf(WatchWake.BLUETOOTH, WatchWake.DO_NOT_DISTURB, WatchWake.CALENDAR),
            watchWakes(listOf(car, quiet, meeting, mac)),
        )
    }

    @Test
    fun `no wake for a scenario the watch does not show`() {
        val phoneOnly = watchScenario(listOf(Condition.BtConnected("AA:BB:CC:DD:EE:FF")))
        val disabled = onWatch(watchScenario(listOf(Condition.CalendarEvent()))).copy(enabled = false)
        val blocked = onWatch(
            watchScenario(listOf(Condition.BtConnected("AA:BB:CC:DD:EE:FF"), Condition.Wifi(WifiMode.ANY))),
        )
        val silent = onWatch(watchScenario(listOf(Condition.TimeWindow("08:00", "09:00"))))

        assertEquals(emptySet<WatchWake>(), watchWakes(listOf(phoneOnly, disabled, blocked, silent)))
    }

    @Test
    fun `the Bluetooth wake listens for the named devices, or for any while one condition names none`() {
        val car = onWatch(watchScenario(listOf(Condition.BtConnected("aa:bb:cc:dd:ee:ff"))))
        val headset = onWatch(watchScenario(listOf(Condition.BtConnected("11:22:33:44:55:66"))))
        val anyDevice = onWatch(watchScenario(listOf(Condition.BtConnected())))
        val phoneOnly = watchScenario(listOf(Condition.BtConnected()))

        assertEquals(setOf("AA:BB:CC:DD:EE:FF", "11:22:33:44:55:66"), watchBluetoothDevices(listOf(car, headset)))
        assertEquals(setOf("AA:BB:CC:DD:EE:FF"), watchBluetoothDevices(listOf(car, phoneOnly)))
        assertEquals(null, watchBluetoothDevices(listOf(car, anyDevice)))
        assertEquals(emptySet<String>(), watchBluetoothDevices(emptyList()))
    }

    @Test
    fun `a projection measures the signalled states, and the Mac for a lock button`() {
        val car = onWatch(watchScenario(listOf(Condition.BtConnected("AA:BB:CC:DD:EE:FF"))))
        val lockButton = template(actions = listOf(system(SystemActionType.MAC_LOCK)))
        val lock = onWatch(watchScenario(emptyList(), content = lockButton))
        val door = Condition.HaEvent("door", durationSec = 60)
        val gated = onWatch(watchScenario(listOf(door, Condition.Charging(), Condition.TimeWindow("08:00", "09:00"))))

        assertEquals(listOf(gated), watchScenarios(listOf(gated)))
        assertEquals(StateNeeds(setOf(StateAspect.BLUETOOTH)), watchStateNeeds(listOf(car, gated)))
        assertEquals(StateNeeds(setOf(StateAspect.MAC)), watchStateNeeds(listOf(lock)))
        assertEquals(StateNeeds(emptySet()), watchStateNeeds(listOf(gated)))
    }

    private fun onWatch(scenario: Scenario): Scenario =
        scenario.copy(surfaces = listOf(Surface.PHONE, Surface.WATCH))

    private val stateTypes = ConditionType.entries.filterNot { it.isInstant }

    private fun watchScenario(
        conditions: List<Condition>,
        match: ConditionMatch = ConditionMatch.ALL,
        content: TileContent = template(),
    ): Scenario = scenario("w", conditions = conditions).copy(match = match, content = content)

    private fun template(
        text: String = "Text",
        actions: List<TapAction> = listOf(TapAction.App("com.example")),
    ): TileContent.Template = TileContent.Template(
        layout = TemplateLayout.TEXT_ONLY,
        text = text,
        items = listOf(TemplateItem(actions = actions)),
    )

    private fun system(type: SystemActionType) = TapAction.SystemAction(type)

    private companion object {
        val NONE = emptyList<WatchBlock>()

        val BRIDGE_SIGNALLED = setOf(ConditionType.MAC_NEARBY, ConditionType.MAC_LOCKED)

        val UNSIGNALLED = setOf(
            ConditionType.CHARGING,
            ConditionType.VAULT_UNLOCKED,
            ConditionType.WIFI,
            ConditionType.AUDIO_OUTPUT,
            ConditionType.MEDIA_PLAYING,
            ConditionType.HA_STATE,
            ConditionType.RINGER_MODE,
        )

        @Suppress("CyclomaticComplexMethod")
        fun sample(type: ConditionType): Condition = when (type) {
            ConditionType.TIME_WINDOW -> Condition.TimeWindow(from = "18:00", to = "23:00")
            ConditionType.BT_CONNECTED -> Condition.BtConnected()
            ConditionType.WIFI -> Condition.Wifi(WifiMode.SSID, ssid = "Home")
            ConditionType.CHARGING -> Condition.Charging()
            ConditionType.AUDIO_OUTPUT -> Condition.AudioOutput()
            ConditionType.MEDIA_PLAYING -> Condition.MediaPlaying()
            ConditionType.RINGER_MODE -> Condition.RingerMode(RingerModeState.SILENT)
            ConditionType.CALENDAR_EVENT -> Condition.CalendarEvent()
            ConditionType.HA_STATE -> Condition.HaState(entity = "media_player.tv", states = listOf("playing"))
            ConditionType.MAC_NEARBY -> Condition.MacNearby()
            ConditionType.MAC_LOCKED -> Condition.MacLocked()
            ConditionType.VAULT_UNLOCKED -> Condition.VaultUnlocked()
            ConditionType.TIME_INSTANT -> Condition.TimeInstant(at = "07:00")
            ConditionType.ALARM -> Condition.Alarm()
            ConditionType.BT_DISCONNECTED -> Condition.BtDisconnected()
            ConditionType.NOTIFICATION -> Condition.NotificationFrom("com.example")
            ConditionType.HA_EVENT -> Condition.HaEvent("doorbell")
            ConditionType.NOTIFICATION_ENDED -> Condition.NotificationEnded("com.example")
            ConditionType.PLACE_SAVED -> Condition.PlaceSaved()
            ConditionType.MANUAL -> Condition.Manual
        }
    }
}
