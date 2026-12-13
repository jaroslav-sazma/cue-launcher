package app.cue.launcher.watch.di

import android.app.Application
import app.cue.launcher.watch.datalayer.PeerStatusStore
import app.cue.launcher.watch.datalayer.PhoneHaStates
import app.cue.launcher.watch.datalayer.PhoneLink
import app.cue.launcher.watch.datalayer.WatchContentStore
import app.cue.launcher.watch.tap.TapRunner
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides

@DependencyGraph(AppScope::class)
interface WatchGraph {

    val phoneLink: PhoneLink

    val contentStore: WatchContentStore

    val peerStatus: PeerStatusStore

    val tapRunner: TapRunner

    val haStates: PhoneHaStates

    @DependencyGraph.Factory
    fun interface Factory {
        fun create(@Provides application: Application): WatchGraph
    }
}
