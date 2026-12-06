package app.cue.launcher.tv.inputs

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.Locale

// Debug only: lines written into files/fake-inputs.txt (through run-as, see CONTRIBUTING.md) stand in
// for the TV's inputs, of which the emulator reports none. Each line is "<kind>[,off] <label>", the
// kind one of InputKind's names in lower case, ",off" for nothing connected; a tuner is the TV's own,
// the rest are passthrough. Without the file the row reads the TV's real inputs.
internal fun fakeInputsOverride(context: Context): List<TvInput>? {
    val file = File(context.filesDir, OVERRIDE_FILE).takeIf { it.isFile } ?: return null
    val lines = try {
        file.readLines()
    } catch (failure: IOException) {
        Log.w(TAG, "The fake inputs could not be read", failure)
        return null
    }
    return lines.mapIndexedNotNull { index, line ->
        val (head, label) = line.trim().split(' ', limit = 2).takeIf { it.size == 2 } ?: return@mapIndexedNotNull null
        val kindName = head.substringBefore(',')
        val kind = InputKind.entries.firstOrNull { it.name.lowercase(Locale.ROOT) == kindName } ?: InputKind.Other
        TvInput(
            id = "$FAKE_PREFIX$index",
            label = label.trim(),
            kind = kind,
            passthrough = kind != InputKind.Tuner,
            packageName = FAKE_PACKAGE,
            connection = if (head.endsWith(",off")) InputConnection.Disconnected else InputConnection.Connected,
        )
    }
}

private const val OVERRIDE_FILE = "fake-inputs.txt"
private const val FAKE_PREFIX = "fake/"
private const val TAG = "CueTvInputs"

// No app answers it, so a fake tuner's fallback fails as a missing one would.
private const val FAKE_PACKAGE = "fake.inputs"
