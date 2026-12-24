package app.cue.launcher.data.reader

// android.util.Log throws in the JVM tests, so the pure layer logs through this.
fun interface ReaderLog {

    fun warn(message: String, error: Throwable)

    companion object {
        val NONE = ReaderLog { _, _ -> }
    }
}
