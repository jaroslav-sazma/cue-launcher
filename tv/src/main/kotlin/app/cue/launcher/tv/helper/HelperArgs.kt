package app.cue.launcher.tv.helper

import java.security.MessageDigest

// Everything the helper knows about the launcher that started it arrives here, from the running
// build: the debug and the release launcher each run a helper of their own beside the other.
internal data class HelperArgs(
    val packageName: String,
    val authority: String,
    val signingDigest: String,
    val identity: HelperIdentity,
    // The app whose videos the YouTube switch follows: YouTube itself, unless a debug build names a
    // stand-in (youtubeTargetOverride).
    val target: String,
) {
    fun toArgv(): List<String> = listOf(
        "$PACKAGE$packageName",
        "$AUTHORITY$authority",
        "$DIGEST$signingDigest",
        "$VERSION_CODE${identity.versionCode}",
        "$PROTOCOL${identity.protocol}",
        "$STAMP${identity.stamp}",
        "$TARGET$target",
    )

    companion object {
        private const val PACKAGE = "--package="
        private const val AUTHORITY = "--authority="
        private const val DIGEST = "--digest="
        private const val VERSION_CODE = "--version-code="
        private const val PROTOCOL = "--protocol="
        private const val STAMP = "--stamp="
        private const val TARGET = "--target="
        private val NAME = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
        private val HEX_DIGEST = Regex("[0-9a-f]{64}")

        // Null unless every argument is there once and well-formed.
        @Suppress("ReturnCount") // one per argument it refuses
        fun parse(argv: List<String>): HelperArgs? {
            if (argv.size != PREFIXES.size) return null
            fun value(prefix: String): String? = argv.singleOrNull { it.startsWith(prefix) }?.removePrefix(prefix)
            val identity = HelperIdentity(
                protocol = value(PROTOCOL)?.toIntOrNull()?.takeIf { it > 0 } ?: return null,
                versionCode = value(VERSION_CODE)?.toLongOrNull()?.takeIf { it > 0 } ?: return null,
                stamp = value(STAMP)?.toLongOrNull()?.takeIf { it >= 0 } ?: return null,
            )
            return HelperArgs(
                packageName = value(PACKAGE)?.takeIf(NAME::matches) ?: return null,
                authority = value(AUTHORITY)?.takeIf(NAME::matches) ?: return null,
                signingDigest = value(DIGEST)?.takeIf(HEX_DIGEST::matches) ?: return null,
                identity = identity,
                target = value(TARGET)?.takeIf(NAME::matches) ?: return null,
            )
        }

        private val PREFIXES = listOf(PACKAGE, AUTHORITY, DIGEST, VERSION_CODE, PROTOCOL, STAMP, TARGET)
    }
}

// The command adbd's exec: service runs through sh -c. Trap: exec:, never shell:, whose terminal
// takes its processes along when the connection ends. Even under exec: a helper behind nohup alone
// was lost now and then on the emulator: the launcher closes the connection the moment the shell
// exits, and what adbd does to the shell's process group then can come before nohup has run. So the
// shell ignores the hang-up before it forks, the helper leaves the group for a session of its own and
// is left to init, and its streams point nowhere so the connection can close at once. It stays in
// adbd's cgroup, though, which the shell cannot leave and init ends with adbd: the helper lives only
// while USB debugging is on. Null for a
// path the shell could read as more than one word. The heap cap, a VM option before the directory,
// bounds what a leak could take.
internal fun helperStartCommand(classPath: String, entryClass: String, args: HelperArgs): String? {
    if (!SAFE_PATH.matches(classPath)) return null
    val argv = listOf(APP_PROCESS, HEAP_CAP, APP_PROCESS_DIR, entryClass) + args.toArgv()
    return "trap '' HUP; CLASSPATH=${quoted(classPath)} setsid ${argv.joinToString(" ", transform = ::quoted)} " +
        "</dev/null >/dev/null 2>&1 &"
}

private fun quoted(word: String): String {
    require('\'' !in word) { "A quote in a helper argument" }
    return "'$word'"
}

// One digest for the package's signers, whichever order the system lists them in; the launcher
// passes its own, and the helper holds every provider it calls to it.
internal fun signingDigestOf(signers: List<ByteArray>): String =
    sha256Hex(signers.map(::sha256Hex).sorted().joinToString(":").toByteArray())

private fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private val SAFE_PATH = Regex("/[A-Za-z0-9._~=+/-]+\\.apk")
private const val APP_PROCESS = "app_process"
private const val HEAP_CAP = "-Xmx16m"
private const val APP_PROCESS_DIR = "/system/bin"
