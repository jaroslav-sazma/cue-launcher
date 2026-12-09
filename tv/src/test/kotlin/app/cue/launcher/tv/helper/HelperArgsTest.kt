package app.cue.launcher.tv.helper

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HelperArgsTest {

    @Test
    fun `the arguments come back as they were given`() {
        assertEquals(ARGS, HelperArgs.parse(ARGS.toArgv()))
        assertEquals(ARGS, HelperArgs.parse(ARGS.toArgv().reversed()))
    }

    @Test
    fun `the debug build's names reach the helper as they are, not the release's`() {
        val argv = ARGS.toArgv()

        assertTrue("--package=app.cue.launcher.tv.debug" in argv)
        assertTrue("--authority=app.cue.launcher.tv.debug.helper" in argv)
        assertEquals("app.cue.launcher.tv.debug.helper", HelperProtocol.lockName(ARGS.packageName))
        assertEquals("app.cue.launcher.helper", HelperProtocol.authority("app.cue.launcher"))
    }

    @Test
    fun `anything missing, repeated, unknown or malformed is refused`() {
        val argv = ARGS.toArgv()
        val broken = listOf(
            argv.drop(1),
            argv + argv.first(),
            argv.dropLast(1) + "--extra=1",
            argv.map { if (it.startsWith("--package=")) "--package=app.cue;reboot" else it },
            argv.map { if (it.startsWith("--authority=")) "--authority=x" else it },
            argv.map { if (it.startsWith("--digest=")) "--digest=${DIGEST.uppercase()}" else it },
            argv.map { if (it.startsWith("--digest=")) "--digest=${DIGEST.drop(1)}" else it },
            argv.map { if (it.startsWith("--version-code=")) "--version-code=0" else it },
            argv.map { if (it.startsWith("--protocol=")) "--protocol=one" else it },
            argv.map { if (it.startsWith("--stamp=")) "--stamp=-1" else it },
            argv.map { if (it.startsWith("--target=")) "--target=youtube" else it },
            argv.filterNot { it.startsWith("--target=") },
        )

        broken.forEach { assertNull(HelperArgs.parse(it)) { "accepted $it" } }
    }

    @Test
    fun `the start command detaches the helper from the adb connection and caps its heap`() {
        val command = helperStartCommand(APK, ENTRY, ARGS)

        val expected = "trap '' HUP; CLASSPATH='$APK' setsid 'app_process' '-Xmx16m' '/system/bin' '$ENTRY' " +
            ARGS.toArgv().joinToString(" ") { "'$it'" } + " </dev/null >/dev/null 2>&1 &"
        assertEquals(expected, command)
    }

    @Test
    fun `a path the shell would read as more than one word starts nothing`() {
        listOf(
            "/data/app/base apk.apk",
            "/data/app/x'y/base.apk",
            "/data/app/x;reboot/base.apk",
            "/data/app/\$(id)/base.apk",
            "relative/base.apk",
            "/data/app/x/base.jar",
        ).forEach { assertNull(helperStartCommand(it, ENTRY, ARGS)) { "started from $it" } }
    }

    @Test
    fun `the signing digest does not depend on the order the signers come in`() {
        val first = byteArrayOf(1, 2, 3)
        val second = byteArrayOf(4, 5, 6)

        val digest = signingDigestOf(listOf(first, second))

        assertEquals(digest, signingDigestOf(listOf(second, first)))
        assertNotEquals(digest, signingDigestOf(listOf(first)))
        assertTrue(Regex("[0-9a-f]{64}").matches(digest))
    }

    private companion object {
        const val DIGEST = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        const val APK = "/data/app/~~bS9x_Q==/app.cue.launcher.tv.debug-Zx3-k1A==/base.apk"
        const val ENTRY = "app.cue.launcher.tv.helper.HelperMain"
        val ARGS = HelperArgs(
            packageName = "app.cue.launcher.tv.debug",
            authority = "app.cue.launcher.tv.debug.helper",
            signingDigest = DIGEST,
            identity = HelperIdentity(protocol = 1, versionCode = 100002, stamp = 1_765_000_000_000),
            target = HelperProtocol.YOUTUBE_PACKAGE,
        )
    }
}
