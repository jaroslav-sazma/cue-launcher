package app.cue.launcher.watch

import android.app.Application
import app.cue.launcher.watch.di.WatchGraph
import dev.zacsweers.metro.createGraphFactory

class WatchApplication : Application() {

    val graph: WatchGraph by lazy { createGraphFactory<WatchGraph.Factory>().create(this) }
}
