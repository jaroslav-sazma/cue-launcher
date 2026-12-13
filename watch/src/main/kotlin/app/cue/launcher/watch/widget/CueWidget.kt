package app.cue.launcher.watch.widget

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.glance.wear.GlanceWearWidget
import androidx.glance.wear.WearWidgetData
import androidx.glance.wear.WearWidgetDocument
import androidx.glance.wear.core.ContainerInfo
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.core.WearWidgetRawContent
import androidx.wear.compose.remote.material3.RemoteMaterialTheme
import androidx.wear.compose.remote.material3.dynamicRemoteColorScheme
import app.cue.launcher.watch.CueColorScheme
import app.cue.launcher.watch.WatchApplication
import app.cue.launcher.watch.stack.MAX_SHOWN
import app.cue.launcher.watch.stack.offlineContent
import app.cue.launcher.watch.stack.planWidget
import app.cue.launcher.watch.stack.stackAt
import app.cue.launcher.watch.tap.WatchOpener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The one widget of the carousel. Each render is one short step: the stored content, what was learnt
// about the phone's app, and a single query whether a phone is in range at all. The document then
// switches between the entries by the host's clock, so nothing here runs again until the phone
// sends something new or the phone's reach changes.
class CueWidget : GlanceWearWidget() {

    // The document is captured here rather than by Glance, so that its size is known: past the budget
    // the latest-starting candidates go, well before the 400 KB at which the host refuses it.
    // captureRawContent is restricted to Glance's own group in this alpha.
    @SuppressLint("RestrictedApi")
    override suspend fun provideWidgetData(context: Context, params: WearWidgetParams): WearWidgetData {
        val graph = (context.applicationContext as WatchApplication).graph
        val inRange = graph.phoneLink.phoneInRange()
        val status = withContext(Dispatchers.IO) { graph.peerStatus.status() }
        val content = graph.contentStore.content()
        val time = HostClock.time()
        val compact = params.containerType == ContainerInfo.CONTAINER_TYPE_SMALL
        val size = if (compact) WidgetSize.COMPACT else WidgetSize.LARGE
        val texts = WidgetTexts(context)
        val now = System.currentTimeMillis()
        // Out of the phone's range only a remembered place that Maps here can walk to stays.
        val shown = if (inRange == false) {
            offlineContent(content) { WatchOpener.opensPlaceHere(context, it) }
                ?.takeIf { stackAt(it, now).isNotEmpty() }
        } else {
            content
        }
        var maxShown = MAX_SHOWN
        while (true) {
            val face = faceOf(inRange, offlinePlace = shown != null, status) {
                WidgetFace.Stack(
                    plan = planWidget(shown, now, timed = time != null, maxShown = maxShown),
                    timed = time != null,
                )
            }
            val raw = document(context, face, size, texts, time).captureRawContent(context, params, false)
            val bytes = raw.rcDocument.size
            Log.i(
                TAG,
                "Render: container ${params.containerType}, ${params.widthDp}x${params.heightDp} dp, " +
                    "padding ${params.horizontalPaddingDp}/${params.verticalPaddingDp}, " +
                    "corner ${params.cornerRadiusDp}, $size, ${face.summary}, phone in range $inRange, " +
                    "host clock ${time != null}, $bytes bytes",
            )
            if (bytes <= SIZE_BUDGET || face !is WidgetFace.Stack || maxShown == 0) return Captured(raw)
            maxShown /= 2
        }
    }

    private fun document(context: Context, face: WidgetFace, size: WidgetSize, texts: WidgetTexts, time: HostTime?) =
        WearWidgetDocument(
            background = {
                RemoteMaterialTheme(colorScheme = dynamicRemoteColorScheme(CueColorScheme)) {
                    val surface = RemoteMaterialTheme.colorScheme.surfaceContainer
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(surface))
                }
            },
        ) {
            RemoteMaterialTheme(colorScheme = dynamicRemoteColorScheme(CueColorScheme)) {
                WidgetBody(context, face, size, texts, time)
            }
        }

    @SuppressLint("RestrictedApi")
    private class Captured(private val raw: WearWidgetRawContent) : WearWidgetData {
        override suspend fun captureRawContent(
            context: Context,
            params: WearWidgetParams,
            isInspectionMode: Boolean,
        ): WearWidgetRawContent = raw
    }

    private companion object {
        const val TAG = "CueWidget"
        const val SIZE_BUDGET = 160 * 1024
    }
}
