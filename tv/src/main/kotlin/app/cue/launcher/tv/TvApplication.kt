package app.cue.launcher.tv

import android.app.Application
import android.os.StrictMode
import androidx.work.Configuration
import app.cue.launcher.tv.di.TvGraph
import dev.zacsweers.metro.createGraphFactory

// WorkManager starts on demand, when the News job is first scheduled or run, instead of through its
// startup initializer on every process start; the manifest removes that one.
class TvApplication : Application(), Configuration.Provider {

    lateinit var graph: TvGraph
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(graph.workerFactory).build()

    // The debug build logs disk and network access on the main thread (tag StrictMode), which on the
    // TV's slow storage is a dropped frame; see CONTRIBUTING's TV performance notes.
    override fun onCreate() {
        super.onCreate()
        graph = createGraphFactory<TvGraph.Factory>().create(this)
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .build(),
            )
        }
    }
}
