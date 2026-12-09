package app.cue.launcher.tv.helper

import kotlinx.coroutines.flow.MutableStateFlow

// The launcher's side of the helper's binder: records each call; stop ends it as the real one does,
// and answer() stands for the hello of a helper just started.
internal class FakeHelper(initial: HelperState = HelperState.Unknown) : HelperControl {
    override val state = MutableStateFlow(initial)
    val calls = ArrayList<String>()

    fun answer() {
        state.value = HelperState.Running
    }

    override fun starting() {
        calls += "starting"
        if (state.value != HelperState.Running) state.value = HelperState.Starting
    }

    override fun startFailed() {
        state.compareAndSet(HelperState.Starting, HelperState.Stopped)
    }

    override suspend fun setFeatures(features: HelperFeatures): Boolean {
        calls += "features ${features.bits}"
        return state.value == HelperState.Running
    }

    override suspend fun stop(): Boolean {
        calls += "stop"
        return (state.value == HelperState.Running).also { state.value = HelperState.Stopped }
    }
}
