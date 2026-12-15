package app.cue.launcher.watch.widget

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clearAndSetSemantics
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.contentDescription
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.semantics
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

// The one widget of the carousel. Each render is one short step: the stored content, what was learnt
// about the phone's app, and whether a phone is in range at all, which the process knows from the
// phone's capability or asks in a single query beside reading the content. The document then
// switches between the entries by the host's clock, so nothing here runs again until the phone
// sends something that changes what it draws, the phone's reach changes it or the last render is half
// a day old when the phone sends something or the app starts (RedrawStaleWidget).
class CueWidget : GlanceWearWidget() {

    // The document is captured here rather than by Glance, so that its size is known: past the budget
    // the latest-starting candidates go, well before the 400 KB at which the host refuses it.
    // captureRawContent is restricted to Glance's own group in this alpha.
    @SuppressLint("RestrictedApi")
    override suspend fun provideWidgetData(context: Context, params: WearWidgetParams): WearWidgetData {
        val graph = (context.applicationContext as WatchApplication).graph
        val now = System.currentTimeMillis()
        val (inRange, content) = coroutineScope {
            val reach = async { graph.phoneLink.phoneInRange() }
            val content = graph.contentStore.content()
            reach.await() to content
        }
        val status = withContext(Dispatchers.IO) {
            recordRender(context, now, phoneAway = inRange == false)
            graph.peerStatus.status()
        }
        val compact = params.containerType == ContainerInfo.CONTAINER_TYPE_SMALL
        val size = if (compact) WidgetSize.COMPACT else WidgetSize.LARGE
        val texts = WidgetTexts(context)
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
                WidgetFace.Stack(planWidget(shown, now, maxShown = maxShown))
            }
            val raw = document(context, face, size, texts).captureRawContent(context, params, false)
            val bytes = raw.rcDocument.size
            Log.i(
                TAG,
                "Render: container ${params.containerType}, ${params.widthDp}x${params.heightDp} dp, " +
                    "padding ${params.horizontalPaddingDp}/${params.verticalPaddingDp}, " +
                    "corner ${params.cornerRadiusDp}, $size, ${face.summary}, phone in range $inRange, $bytes bytes",
            )
            if (bytes <= SIZE_BUDGET || face !is WidgetFace.Stack || maxShown == 0) return Captured(raw)
            maxShown /= 2
        }
    }

    // Trap: the host lays the content out inside the container's padding (WearWidgetContainer in
    // glance-wear), so a target in the content leaves a rim of some 8 dp around it that opens
    // nothing. The background fills the whole container unpadded, under the content, which holds no
    // target of its own, so the player hands a tap anywhere on the widget down to the one target
    // there, which also says what the shown tile says.
    private fun document(context: Context, face: WidgetFace, size: WidgetSize, texts: WidgetTexts) =
        WearWidgetDocument(
            background = {
                RemoteMaterialTheme(colorScheme = dynamicRemoteColorScheme(CueColorScheme)) {
                    val surface = RemoteMaterialTheme.colorScheme.surfaceContainer
                    val description = faceDescription(face, texts)
                    RemoteBox(
                        modifier = RemoteModifier
                            .fillMaxSize()
                            .background(surface)
                            .clickable(openAction())
                            .semantics { contentDescription = description },
                    )
                }
            },
        ) {
            // The texts of every candidate tile, the hidden ones too, would each be read out; the
            // target alone speaks, with the shown tile's words.
            RemoteMaterialTheme(colorScheme = dynamicRemoteColorScheme(CueColorScheme)) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().clearAndSetSemantics {}) {
                    WidgetBody(context, face, size, texts)
                }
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
