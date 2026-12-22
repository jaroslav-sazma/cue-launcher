package app.cue.launcher.tv.helper

import android.util.Log
import java.io.File
import java.io.IOException
import java.util.Collections

// One "Navigated to" line of Cobalt, the engine of YouTube for TV, which logs every route it takes.
// videoId is null for a route other than a video: the end of watching.
internal data class CobaltNavigation(val user: Int, val wallMillis: Long, val videoId: String?)

// A line as `logcat -v uid -v epoch` prints it. Null for another tag, for any uid but the target's —
// logd took it from the writer's socket, so another app cannot log as YouTube — or for no navigation.
// A route that is no watch, or a watch whose id is malformed, leaves any video.
internal fun cobaltNavigationOf(line: String, targetAppId: Int): CobaltNavigation? {
    val (uidText, message) = COBALT_LINE.matchEntire(line)?.destructured ?: return null
    val uid = uidText.toIntOrNull()?.takeIf { HelperProtocol.appIdOf(it) == targetAppId }
    val url = message.substringAfter(NAVIGATED, "").substringBefore(' ')
    val wall = logWallMillisOf(line)
    return if (uid == null || url.isEmpty() || wall == null) {
        null
    } else {
        CobaltNavigation(HelperProtocol.userOf(uid), wall, watchedIdOf(url))
    }
}

internal fun watchedIdOf(url: String): String? {
    val route = url.substringAfter('#', "")
    if (route.substringBefore('?') != WATCH_ROUTE) return null
    return route.substringAfter('?', "").split('&')
        .firstOrNull { it.startsWith(VIDEO_PARAMETER) }
        ?.removePrefix(VIDEO_PARAMETER)
        ?.takeIf(VIDEO_ID::matches)
}

// The time a line was logged at, for a restart to go on from.
internal fun logWallMillisOf(line: String): Long? = LOG_TIME.find(line)?.destructured
    ?.let { (seconds, millis) -> seconds.toLongOrNull()?.let { it * MILLIS_PER_SECOND + millis.toLong() } }

// Of the filters only the time reaches logd, so logcat is handed every line of the buffer from then
// on and drops, in its own process, those of other uids, of other tags and naming no navigation: no
// other line reaches the helper, though logcat wakes for each. The uids are the ones logd stamps
// each line with. Traps: -T with a count counts lines before the tag filter, so it brings back
// nothing but the buffer's last line; a time brings back every line since, so a restart goes on
// from the last line seen, read again. And -e searches the message, which Cobalt starts with a
// prefix of its own ("… shell.cc:688] Navigated to …"), so the pattern is not anchored.
internal fun cobaltLogCommand(uids: List<Int>, sinceWallMillis: Long): List<String> = listOf(
    "logcat", "-b", "main", "-v", "uid", "-v", "epoch",
    "-T", "${sinceWallMillis / MILLIS_PER_SECOND}." +
        (sinceWallMillis % MILLIS_PER_SECOND).toString().padStart(MILLIS_DIGITS, '0'),
    "--uid=${uids.joinToString(",")}",
    "-s", "$COBALT_TAG:I",
    "-e", NAVIGATED,
)

// The reading thread's own filter behind -e: only a line that may name a navigation is handed on.
internal fun mayNavigate(line: String): Boolean = NAVIGATED in line

// A logcat that a helper killed by a signal left behind: init's now, under this uid, and started with
// exactly the arguments cobaltLogCommand gives, whatever its time and uids.
internal fun isOrphanedCobaltLog(argv: List<String>, parent: Int, uid: Int, ownUid: Int): Boolean {
    if (parent != INIT_PID || uid != ownUid) return false
    val shape = cobaltLogCommand(listOf(0), 0L)
    return argv.size == shape.size && argv.indices.all { i ->
        when {
            shape[i].startsWith(UID_OPTION) -> LOG_UIDS.matches(argv[i])
            i > 0 && shape[i - 1] == SINCE_OPTION -> LOG_SINCE.matches(argv[i])
            else -> argv[i] == shape[i]
        }
    }
}

// Trap: the child outlives a helper killed by a signal until its next line finds the pipe closed — a
// silent YouTube may never log one — so a helper starting ends those an earlier one left.
internal fun killOrphanedCobaltLogs() {
    val ownUid = android.os.Process.myUid()
    File("/proc").listFiles().orEmpty().mapNotNull { it.name.toIntOrNull() }.forEach { pid ->
        try {
            val dir = File("/proc", pid.toString())
            val argv = File(dir, "cmdline").readText().split('\u0000').dropLastWhile { it.isEmpty() }
            val parent = File(dir, "stat").readText().substringAfterLast(')').trim().split(' ')[1].toInt()
            val uid = File(dir, "status").readLines().first { it.startsWith("Uid:") }.split(WHITESPACE)[1].toInt()
            if (isOrphanedCobaltLog(argv, parent, uid, ownUid)) {
                Log.i(TAG, "Ending the logcat $pid an earlier helper left")
                android.os.Process.killProcess(pid)
            }
        } catch (_: IOException) {
            // Gone while it was read.
        } catch (_: RuntimeException) {
            // Gone mid-read, or a format of /proc not meant for this.
        }
    }
}

internal fun isVideoId(id: String): Boolean = VIDEO_ID.matches(id)

private val COBALT_LINE = Regex("""\s*\d+\.\d{3}\s+(\d+)\s+\d+\s+\d+\s+I\s+cobalt\s*:\s?(.*)""")
private val LOG_TIME = Regex("""^\s*(\d+)\.(\d{3})\s""")
private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
private val LOG_SINCE = Regex("""\d+\.\d{3}""")
private val LOG_UIDS = Regex("""--uid=\d+(,\d+)*""")
private val WHITESPACE = Regex("""\s+""")
private const val UID_OPTION = "--uid="
private const val SINCE_OPTION = "-T"
private const val INIT_PID = 1
private const val TAG = "CueTvHelper"
private const val NAVIGATED = "Navigated to "
private const val WATCH_ROUTE = "/watch"
private const val VIDEO_PARAMETER = "v="
private const val COBALT_TAG = "cobalt"
private const val MILLIS_PER_SECOND = 1_000L
private const val MILLIS_DIGITS = 3

// The logcat child, read on a thread of its own while any profile follows YouTube; each navigation
// line goes to onLine there. A child that ends — logd restarted, the process killed — is started
// again after a pause that doubles up to a minute, from the time of the last line it gave. Every exit
// the helper takes itself ends the child too, through stop() or the shutdown hook; one killed by a
// signal leaves it to the next helper (killOrphanedCobaltLogs).
internal class HelperLog(private val onLine: (String) -> Unit) {
    private var run: Run? = null

    // The uids of the target in the profiles followed; none stops reading.
    fun follow(uids: List<Int>, sinceWallMillis: Long) {
        if (run?.uids == uids) return
        stop()
        if (uids.isNotEmpty()) run = Run(uids, sinceWallMillis).also { it.start() }
    }

    fun stop() {
        run?.end()
        run = null
    }

    private inner class Run(val uids: List<Int>, private var since: Long) : Thread("cobalt-log") {
        @Volatile
        private var ended = false

        @Volatile
        private var child: Process? = null

        init {
            isDaemon = true
        }

        fun end() {
            ended = true
            child?.destroy()
            interrupt()
        }

        override fun run() {
            var pause = FIRST_PAUSE_MILLIS
            while (!ended) {
                val began = System.currentTimeMillis()
                readOnce()
                if (ended) return
                if (System.currentTimeMillis() - began >= MAX_PAUSE_MILLIS) pause = FIRST_PAUSE_MILLIS
                Log.w(TAG, "logcat ended; again in ${pause / MILLIS_PER_SECOND} s")
                try {
                    sleep(pause)
                } catch (_: InterruptedException) {
                    return
                }
                pause = (pause * 2).coerceAtMost(MAX_PAUSE_MILLIS)
            }
        }

        private fun readOnce() {
            val process = try {
                ProcessBuilder(cobaltLogCommand(uids, since)).redirectErrorStream(true).start()
            } catch (failure: IOException) {
                Log.w(TAG, "logcat could not start (${failure.javaClass.simpleName})")
                return
            }
            child = process
            CHILDREN += process
            // Ended between the start and the line above, which end() could not see yet.
            if (ended) process.destroy()
            try {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.takeWhile { !ended }.forEach { line ->
                        logWallMillisOf(line)?.let { since = it }
                        if (mayNavigate(line)) onLine(line)
                    }
                }
            } catch (_: IOException) {
                // Destroyed under the read, or the pipe broke: either way the child is done.
            } finally {
                process.destroy()
                CHILDREN -= process
                child = null
            }
        }
    }

    private companion object {
        // exitProcess runs the shutdown hooks, an uncaught failure's exit included.
        val CHILDREN: MutableSet<Process> = Collections.synchronizedSet(HashSet<Process>()).also { children ->
            Runtime.getRuntime().addShutdownHook(
                Thread { synchronized(children) { children.forEach(Process::destroy) } },
            )
        }
        const val FIRST_PAUSE_MILLIS = 1_000L
        const val MAX_PAUSE_MILLIS = 60_000L
    }
}
