package app.cue.launcher.tv.helper

import app.cue.launcher.tv.helper.HelperTracker.Out
import app.cue.launcher.tv.helper.HelperTracker.Play
import app.cue.launcher.tv.helper.HelperTracker.Playback
import app.cue.launcher.tv.helper.HelperTracker.Video
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HelperTrackerTest {

    private val tracker = HelperTracker()

    @Test
    fun `a pause tells nothing of a guess, and the session's end after half a minute of it tells where it stood`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        val paused = tracker.playback(stopped(60_000, 61_200), at(61_200))
        val left = tracker.destroyed(at(62_000))

        assertEquals(emptyList<Out>(), paused)
        assertEquals(listOf(watched(A, "Video A", 60_000, 62_000)), left)
    }

    @Test
    fun `YouTube leaving the screen after half a minute of a guess tells where it stands, and its end then nothing`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        val left = tracker.left(at(75_200))
        val paused = tracker.playback(stopped(74_300, 75_500), at(75_500))
        val ended = tracker.destroyed(at(76_000))

        assertEquals(listOf(watched(A, "Video A", 74_000, 75_200)), left)
        assertEquals(emptyList<Out>(), paused + ended)
    }

    @Test
    fun `leaving a guess shown less than half a minute tells nothing, and the time away never confirms it`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))
        tracker.playback(stopped(5_000, 6_200), at(6_200))

        val left = tracker.left(at(6_500))
        val next = tracker.navigated(B, 600_000, at(600_000))

        assertEquals(emptyList<Out>(), left + next)
    }

    @Test
    fun `a session that outlives the leaving goes on with its video once it plays again`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))
        tracker.playback(stopped(40_000, 41_200), at(41_200))

        val left = tracker.left(at(41_500))
        tracker.playback(playing(40_000, 600_000), at(600_000))
        val ended = tracker.navigated(B, 660_000, at(660_000))

        assertEquals(listOf(watched(A, "Video A", 40_000, 41_500)), left)
        assertEquals(listOf(watched(A, "Video A", 100_000, 660_000)), ended)
    }

    @Test
    fun `a video that played on while YouTube was away goes on once it is back, with no new state`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        val left = tracker.left(at(41_200))
        tracker.returned(at(101_200))
        val ended = tracker.navigated(B, 161_200, at(161_200))

        assertEquals(listOf(watched(A, "Video A", 40_000, 41_200)), left)
        assertEquals(listOf(watched(A, "Video A", 160_000, 161_200)), ended)
    }

    @Test
    fun `coming back to a paused session, or one that shows something else, goes on with nothing`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))
        tracker.playback(stopped(40_000, 41_200), at(41_200))
        tracker.left(at(41_500))
        tracker.returned(at(100_000))
        val paused = tracker.navigated(B, 200_000, at(200_000))

        tracker.meta("Video B", TEN_MINUTES, at(200_100))
        tracker.playback(playing(0, 200_200), at(200_200))
        tracker.left(at(240_200))
        tracker.meta("Ad", THIRTY_SECONDS, at(250_000))
        tracker.returned(at(260_000))
        val elsewhere = tracker.navigated(C, 400_000, at(400_000))

        assertEquals(emptyList<Out>(), paused + elsewhere)
    }

    @Test
    fun `a confirmed video shown again in a new session tells a pause at once, and its end only once`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))
        val first = tracker.destroyed(at(40_000))

        tracker.meta("Video A", TEN_MINUTES, at(50_000))
        tracker.playback(playing(38_800, 50_100), at(50_100))
        val paused = tracker.playback(stopped(60_000, 61_200), at(61_200))
        val left = tracker.destroyed(at(61_900))

        assertEquals(listOf(watched(A, "Video A", 38_800, 40_000)), first)
        assertEquals(listOf(watched(A, "Video A", 60_000, 61_200)), paused)
        assertEquals(emptyList<Out>(), left)
    }

    @Test
    fun `autoplay ends the previous video where it stood when the next one was navigated to`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        val ended = tracker.navigated(B, 301_200, at(301_900))
        tracker.playback(playing(0, 301_600), at(301_600))
        tracker.meta("Video B", FIVE_MINUTES, at(302_000))
        tracker.playback(playing(0, 302_100), at(302_100))
        val destroyed = tracker.destroyed(at(400_000))

        assertEquals(listOf(watched(A, "Video A", 300_000, 301_200)), ended)
        assertEquals(listOf(watched(B, "Video B", 97_900, 400_000, FIVE_MINUTES)), destroyed)
    }

    @Test
    fun `the next video's metadata a moment before its line end the previous one there, even of the same length`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        tracker.playback(playing(0, 301_000), at(301_000))
        val changed = tracker.meta("Video B", TEN_MINUTES, at(301_100))
        val ended = tracker.navigated(B, 302_000, at(302_100))
        val left = tracker.destroyed(at(400_000))

        assertEquals(emptyList<Out>(), changed)
        assertEquals(listOf(watched(A, "Video A", 299_900, 301_100)), ended)
        assertEquals(listOf(watched(B, "Video B", 99_000, 400_000)), left)
    }

    @Test
    fun `a short video's autoplay with the next one's metadata first names the next one and never the short one`() {
        tracker.navigated(S, 1_000, at(1_000))
        tracker.meta("Short video", NINETY_SECONDS, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        tracker.playback(playing(0, 91_000), at(91_000))
        val changed = tracker.meta("Video B", TEN_MINUTES, at(91_100))
        val navigated = tracker.navigated(B, 92_500, at(92_600))
        val left = tracker.destroyed(at(200_000))

        assertEquals(emptyList<Out>(), changed + navigated)
        assertEquals(listOf(watched(B, "Video B", 109_000, 200_000)), left)
    }

    @Test
    fun `metadata from well before the navigation is the previous video's and names nothing`() {
        tracker.meta("Old video", TEN_MINUTES, at(1_000))
        tracker.navigated(B, 50_000, at(50_000))
        tracker.playback(playing(0, 50_100), at(50_100))

        assertEquals(emptyList<Out>(), tracker.playback(stopped(30_000, 82_100), at(82_100)))

        tracker.meta("Video B", TEN_MINUTES, at(83_000))
        tracker.playback(playing(30_000, 83_100), at(83_100))
        assertEquals(listOf(watched(B, "Video B", 66_900, 120_000)), tracker.destroyed(at(120_000)))
    }

    @Test
    fun `metadata changed less than half a minute before a navigation may be its video, so nothing names it`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Something", TEN_MINUTES, at(20_000))
        tracker.playback(playing(0, 20_100), at(20_100))

        val navigated = tracker.navigated(B, 30_000, at(30_000))
        tracker.meta("Video B", TEN_MINUTES, at(40_000))
        tracker.playback(playing(0, 40_100), at(40_100))

        assertEquals(emptyList<Out>(), navigated + tracker.destroyed(at(100_000)))
    }

    @Test
    fun `the order the log and the session arrive in does not matter, only when each happened`() {
        tracker.meta("Video A", TEN_MINUTES, at(5_000))
        tracker.playback(playing(0, 5_000), at(5_000))

        tracker.navigated(A, 4_000, at(6_000))

        assertEquals(emptyList<Out>(), tracker.playback(stopped(45_000, 50_000), at(50_000)))
        assertEquals(listOf(watched(A, "Video A", 45_000, 50_500)), tracker.destroyed(at(50_500)))
    }

    @Test
    fun `metadata set a moment before the navigation is logged still name its video`() {
        tracker.meta("Video A", TEN_MINUTES, at(1_000))
        tracker.playback(playing(0, 1_000), at(1_000))

        tracker.navigated(A, 2_500, at(2_600))
        tracker.playback(stopped(30_000, 31_000), at(31_000))

        assertEquals(listOf(watched(A, "Video A", 30_000, 31_500)), tracker.destroyed(at(31_500)))
    }

    @Test
    fun `metadata between two navigations a moment apart are neither's`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        val navigated = tracker.navigated(B, 2_000, at(2_000))
        tracker.playback(playing(1_000, 2_100), at(2_100))
        tracker.meta("Video B", FIVE_MINUTES, at(2_500))
        tracker.playback(playing(0, 2_600), at(2_600))

        assertEquals(emptyList<Out>(), navigated + tracker.destroyed(at(60_000)))
    }

    @Test
    fun `the previous item's stop just ahead of the metadata is no start of the next video`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        tracker.playback(stopped(298_800, 300_000), at(300_000))
        tracker.meta("Video B", TEN_MINUTES, at(300_500))
        val ended = tracker.navigated(B, 301_000, at(301_100))
        tracker.playback(playing(0, 302_000), at(302_000))

        assertEquals(listOf(watched(A, "Video A", 299_300, 300_500)), ended)
        assertEquals(listOf(watched(B, "Video B", 38_000, 340_000)), tracker.destroyed(at(340_000)))
    }

    @Test
    fun `a line logcat brings again after a restart changes nothing`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        assertEquals(emptyList<Out>(), tracker.navigated(A, 1_000, at(90_000)))
        assertEquals(emptyList<Out>(), tracker.navigated(B, 900, at(90_000)))
        tracker.playback(stopped(98_800, 100_000), at(100_000))
        assertEquals(listOf(watched(A, "Video A", 98_800, 100_500)), tracker.destroyed(at(100_500)))
    }

    @Test
    fun `a wall clock set back still takes the navigations logged after it`() {
        tracker.navigated(A, 10_000_000, HelperTracker.Clock(10_000_000, 1_000))
        tracker.meta("Video A", TEN_MINUTES, HelperTracker.Clock(10_000_100, 1_100))
        tracker.playback(playing(0, 1_200), HelperTracker.Clock(10_000_200, 1_200))

        val back = HelperTracker.Clock(6_430_000, 31_200)
        val ended = tracker.navigated(B, 6_430_000, back)

        assertEquals(listOf(watched(A, "Video A", 30_000, 6_430_000)), ended)
        assertEquals(emptyList<Out>(), tracker.navigated(B, 6_430_000, back))
    }

    @Test
    fun `a line logged ahead of now, before the clock was set back, is no navigation`() {
        assertEquals(emptyList<Out>(), tracker.navigated(A, 100_000, at(50_000)))

        tracker.navigated(B, 60_000, at(60_000))
        tracker.meta("Video B", TEN_MINUTES, at(60_500))
        tracker.playback(playing(0, 60_600), at(60_600))

        assertEquals(listOf(watched(B, "Video B", 39_400, 100_000)), tracker.destroyed(at(100_000)))
    }

    @Test
    fun `leaving the watch route ends the video, and coming back to it pairs it again`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        val left = tracker.navigated(null, 61_200, at(61_300))
        tracker.playback(stopped(60_000, 61_250), at(61_250))
        tracker.navigated(A, 70_000, at(70_000))
        tracker.playback(playing(60_000, 70_100), at(70_100))
        val again = tracker.playback(stopped(90_000, 90_100), at(90_100))

        assertEquals(listOf(watched(A, "Video A", 60_000, 61_200)), left)
        assertEquals(listOf(watched(A, "Video A", 90_000, 90_100)), again)
    }

    @Test
    fun `shorter metadata under the navigation are an ad, and the guess coming back after it is confirmed`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        val ended = tracker.meta("Something else", FIVE_MINUTES, at(31_200), channel = "Other")
        tracker.playback(playing(0, 31_300), at(31_300))
        val elsePaused = tracker.playback(stopped(20_000, 51_300), at(51_300))
        tracker.playback(playing(30_000, 51_350), at(51_350))
        val back = tracker.meta("Video A", TEN_MINUTES, at(51_400))

        assertEquals(emptyList<Out>(), ended + elsePaused)
        assertEquals(listOf(watched(A, "Video A", 30_000, 31_200)), back)
    }

    @Test
    fun `a mid-roll ad ends the video where it stood, tells nothing of its own, and the video goes on after it`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        // The ad's playback arrives just ahead of its metadata.
        tracker.playback(playing(0, 100_000), at(100_000))
        val adStarted = tracker.meta("Buy this", THIRTY_SECONDS, at(100_050), channel = "Advertiser")
        val adPaused = tracker.playback(stopped(10_000, 110_000), at(110_000))
        tracker.playback(playing(10_000, 110_500), at(110_500))
        tracker.playback(playing(98_850, 130_000), at(130_000))
        val back = tracker.meta("Video A", TEN_MINUTES, at(130_050))
        val paused = tracker.playback(stopped(150_000, 151_200), at(151_200))

        assertEquals(emptyList<Out>(), adStarted + adPaused)
        assertEquals(listOf(watched(A, "Video A", 98_850, 100_050)), back)
        assertEquals(listOf(watched(A, "Video A", 150_000, 151_200)), paused)
    }

    @Test
    fun `an ad long enough to be kept is never told under the video's id`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        tracker.meta("A long ad", FIVE_MINUTES, at(100_000), channel = "Advertiser")
        tracker.playback(playing(0, 100_100), at(100_100))
        val adPaused = tracker.playback(stopped(90_000, 190_100), at(190_100))
        val left = tracker.destroyed(at(191_000))

        assertEquals(emptyList<Out>(), adPaused + left)
    }

    @Test
    fun `a pre-roll ad gives way to the video after it under the same navigation`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Buy this", THIRTY_SECONDS, at(1_200), channel = "Advertiser")
        tracker.playback(playing(0, 1_300), at(1_300))
        val adPaused = tracker.playback(stopped(5_000, 6_300), at(6_300))
        tracker.playback(playing(5_000, 7_000), at(7_000))

        tracker.meta("Video A", TEN_MINUTES, at(31_300))
        tracker.playback(playing(0, 31_400), at(31_400))
        tracker.playback(stopped(60_000, 91_400), at(91_400))

        assertEquals(emptyList<Out>(), adPaused)
        assertEquals(listOf(watched(A, "Video A", 60_000, 92_000)), tracker.destroyed(at(92_000)))
    }

    @Test
    fun `a pre-roll ad of minutes is never told, paused or not, and gives way to the longer video after it`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("A long ad", FIVE_MINUTES, at(1_200), channel = "Advertiser")
        tracker.playback(playing(0, 1_300), at(1_300))
        val adPaused = tracker.playback(stopped(40_000, 41_300), at(41_300))
        tracker.playback(playing(40_000, 50_000), at(50_000))

        tracker.playback(playing(0, 310_000), at(310_000))
        val video = tracker.meta("Video A", TEN_MINUTES, at(310_100))
        val left = tracker.destroyed(at(400_000))

        assertEquals(emptyList<Out>(), adPaused + video)
        assertEquals(listOf(watched(A, "Video A", 90_000, 400_000)), left)
    }

    @Test
    fun `a pre-roll ad longer than the video after it leaves both unnamed`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("A long ad", FIVE_MINUTES, at(1_200), channel = "Advertiser")
        tracker.playback(playing(0, 1_300), at(1_300))

        tracker.playback(playing(0, 300_000), at(300_000))
        tracker.meta("Video A", THREE_MINUTES, at(300_100))

        assertEquals(emptyList<Out>(), tracker.destroyed(at(400_000)))
    }

    @Test
    fun `an ad that clears the metadata is no part of the video either`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))

        val adStarted = tracker.metadata(null, null, 0, late = false, now = at(100_000))
        tracker.playback(playing(0, 100_100), at(100_100))
        val adPaused = tracker.playback(stopped(5_000, 105_100), at(105_100))
        val back = tracker.meta("Video A", TEN_MINUTES, at(130_000))
        tracker.playback(playing(98_800, 130_100), at(130_100))
        val paused = tracker.playback(stopped(120_000, 151_300), at(151_300))

        assertEquals(emptyList<Out>(), adStarted + adPaused)
        assertEquals(listOf(watched(A, "Video A", 98_800, 100_000)), back)
        assertEquals(listOf(watched(A, "Video A", 120_000, 151_300)), paused)
    }

    @Test
    fun `a title changed under the navigation is no video of its own, and leaves the first one unconfirmed`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.meta("Video A (full)", TEN_MINUTES, at(1_150))
        tracker.playback(playing(0, 1_200), at(1_200))

        assertEquals(emptyList<Out>(), tracker.destroyed(at(41_200)))
    }

    @Test
    fun `a new session showing another video with no navigation of its own is not given the last one's id`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))
        val ended = tracker.destroyed(at(61_200))

        tracker.meta("Video B", TWENTY_MINUTES, at(70_000))
        tracker.playback(playing(0, 70_100), at(70_100))

        assertEquals(listOf(watched(A, "Video A", 60_000, 61_200)), ended)
        assertEquals(emptyList<Out>(), tracker.playback(stopped(40_000, 110_100), at(110_100)))
        assertEquals(emptyList<Out>(), tracker.destroyed(at(111_000)))
    }

    @Test
    fun `a new session showing the same video again is paired again`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))
        tracker.playback(playing(0, 1_200), at(1_200))
        tracker.destroyed(at(61_200))

        tracker.meta("Video A", TEN_MINUTES, at(70_000))
        tracker.playback(playing(60_000, 70_100), at(70_100))

        assertEquals(
            listOf(watched(A, "Video A", 100_000, 110_100)),
            tracker.playback(stopped(100_000, 110_100), at(110_100)),
        )
    }

    @Test
    fun `a session that ends right after the navigation leaves it to the session that follows`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.destroyed(at(1_500))

        tracker.meta("Video A", TEN_MINUTES, at(2_000))
        tracker.playback(playing(0, 2_100), at(2_100))
        tracker.playback(stopped(40_000, 42_100), at(42_100))

        assertEquals(listOf(watched(A, "Video A", 40_000, 42_500)), tracker.destroyed(at(42_500)))
    }

    @Test
    fun `Home during a pre-roll ad leaves the navigation to the video the next session shows`() {
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Buy this", THIRTY_SECONDS, at(1_200), channel = "Advertiser")
        tracker.playback(playing(0, 1_300), at(1_300))
        val home = tracker.destroyed(at(20_000))

        tracker.meta("Video A", TEN_MINUTES, at(600_000))
        tracker.playback(playing(0, 600_100), at(600_100))

        assertEquals(emptyList<Out>(), home)
        assertEquals(listOf(watched(A, "Video A", 99_900, 700_000)), tracker.destroyed(at(700_000)))
    }

    @Test
    fun `metadata already shown at the first look name nothing, whatever navigations the log's replay brings`() {
        tracker.meta("Video B", TEN_MINUTES, at(700_000), late = true)
        tracker.playback(playing(300_000, 700_000), at(700_000))

        tracker.navigated(A, 650_000, at(700_100))
        tracker.navigated(B, 680_000, at(700_100))
        val paused = tracker.playback(stopped(310_000, 710_000), at(710_000))
        val left = tracker.destroyed(at(760_000))

        tracker.navigated(C, 770_000, at(770_000))
        tracker.meta("Video C", TEN_MINUTES, at(770_500))
        tracker.playback(playing(0, 770_600), at(770_600))

        assertEquals(emptyList<Out>(), paused + left)
        assertEquals(listOf(watched(C, "Video C", 39_400, 810_000)), tracker.destroyed(at(810_000)))
    }

    @Test
    fun `no state since the video was paired tells nothing`() {
        tracker.playback(playing(0, 0), at(0))
        tracker.navigated(A, 1_000, at(1_000))
        tracker.meta("Video A", TEN_MINUTES, at(1_100))

        assertEquals(emptyList<Out>(), tracker.destroyed(at(40_000)))
    }

    @Test
    fun `sessions that move on from two videos while the log names no route say so after half a minute`() {
        assertEquals(emptyList<Out>(), tracker.meta("First", TEN_MINUTES, at(1_000)))
        assertEquals(emptyList<Out>(), tracker.meta("Second", TEN_MINUTES, at(2_000)))
        assertEquals(emptyList<Out>(), tracker.meta("Third", TEN_MINUTES, at(3_000)))
        assertEquals(listOf(Out.Silent), tracker.playback(playing(0, 33_000), at(33_000)))
        assertEquals(emptyList<Out>(), tracker.playback(stopped(1_000, 34_000), at(34_000)))
    }

    @Test
    fun `a line within half a minute of the third video is no silent log`() {
        listOf("First", "Second", "Third").forEachIndexed { i, title ->
            tracker.meta(title, TEN_MINUTES, at(1_000L * (i + 1)))
        }
        tracker.navigated(null, 10_000, at(10_000))

        assertEquals(emptyList<Out>(), tracker.playback(playing(0, 40_000), at(40_000)))
    }

    @Test
    fun `ads, and a video come back to after one, are no sign of a silent log`() {
        listOf(
            tracker.meta("First", TEN_MINUTES, at(1_000)),
            tracker.meta("Short ad", THIRTY_SECONDS, at(2_000)),
            tracker.meta("Short ad again", THIRTY_SECONDS, at(2_500)),
            tracker.meta("Long ad", FIVE_MINUTES, at(3_000)),
            tracker.meta("First", TEN_MINUTES, at(5_000)),
            tracker.meta("Second", TEN_MINUTES, at(6_000)),
            tracker.playback(playing(0, 60_000), at(60_000)),
        ).forEach { assertEquals(emptyList<Out>(), it) }
    }

    @Test
    fun `the titles of a log that never names a route stay bounded, and coming back to the first still counts`() {
        repeat(10 * HelperTracker.KEPT_SILENT_TITLES) { i -> tracker.meta("Video $i", TEN_MINUTES, at(1_000L + i)) }

        val titles = HelperTracker::class.java.getDeclaredField("silentTitles").apply { isAccessible = true }
        assertEquals(HelperTracker.KEPT_SILENT_TITLES, (titles.get(tracker) as List<*>).size)
        assertEquals(emptyList<Out>(), tracker.meta("Video 1", TEN_MINUTES, at(2_000)))
        assertEquals(listOf("Video 0", "Video 1"), titles.get(tracker))
        assertEquals(emptyList<Out>(), tracker.playback(playing(0, 60_000), at(60_000)))
    }

    @Test
    fun `a log that names routes is never silent`() {
        tracker.navigated(null, 500, at(500))

        listOf("First", "Second", "Third").forEachIndexed { i, title ->
            assertEquals(emptyList<Out>(), tracker.meta(title, TEN_MINUTES, at(1_000L + i)))
        }
        assertEquals(emptyList<Out>(), tracker.playback(playing(0, 60_000), at(60_000)))
    }

    @Test
    fun `playback moves on at its speed from its last update, within the video`() {
        assertEquals(30_000, playing(10_000, 1_000, speed = 2f).positionAt(11_000, TEN_MINUTES))
        assertEquals(TEN_MINUTES, playing(590_000, 1_000).positionAt(61_000, TEN_MINUTES))
        assertEquals(10_000, stopped(10_000, 1_000).positionAt(61_000, TEN_MINUTES))
        assertEquals(10_000, playing(10_000, 5_000).positionAt(1_000, TEN_MINUTES))
        assertEquals(70_000, playing(10_000, 1_000).positionAt(61_000, durationMs = 0))
    }

    private fun HelperTracker.meta(
        title: String,
        duration: Long,
        now: HelperTracker.Clock,
        channel: String = "Channel",
        late: Boolean = false,
    ) = metadata(title, channel, duration, late, now)

    private fun at(wall: Long) = HelperTracker.Clock(wall, wall)

    private fun playing(position: Long, updated: Long, speed: Float = 1f) =
        Playback(Play.Playing, position, updated, speed)

    private fun stopped(position: Long, updated: Long) = Playback(Play.Stopped, position, updated, 0f)

    private fun watched(id: String, title: String, position: Long, at: Long, duration: Long = TEN_MINUTES) =
        Out.Watched(Video(id, title, "Channel", position, duration, at))

    private companion object {
        const val A = "aaaaaaaaaaa"
        const val B = "bbbbbbbbbbb"
        const val C = "ccccccccccc"
        const val S = "sssssssssss"
        const val TWENTY_MINUTES = 1_200_000L
        const val TEN_MINUTES = 600_000L
        const val FIVE_MINUTES = 300_000L
        const val THREE_MINUTES = 180_000L
        const val NINETY_SECONDS = 90_000L
        const val THIRTY_SECONDS = 30_000L
    }
}
