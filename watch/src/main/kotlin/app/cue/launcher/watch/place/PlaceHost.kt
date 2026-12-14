package app.cue.launcher.watch.place

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.ConfirmationDialogDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SuccessConfirmationDialog
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.confirmationDialogCurvedText
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.watch.R
import app.cue.launcher.watch.glyph.GlyphVectors
import app.cue.launcher.watch.tap.FailureDialog
import app.cue.launcher.watch.tap.rememberLast
import app.cue.launcher.wearcontract.FixProgress

// The progress while the phone is asked and the fix is read, the reason for the location before the
// system's prompt, the way to the settings when no prompt can help, and the dialog that ends it.
// The screen stays on while the fix is read, which can take up to thirty seconds, so the wrist
// going down does not give it up.
@Composable
fun PlaceHost(session: PlaceSession, onAllow: () -> Unit, onSettings: () -> Unit) {
    val step by session.step.collectAsStateWithLifecycle()
    val failure = rememberLast((step as? PlaceStep.Failed)?.reason)

    val progress = when (step) {
        PlaceStep.Checking -> R.string.place_checking
        PlaceStep.Saving -> R.string.place_saving
        else -> null
    }
    if (progress != null) {
        KeepScreenOn()
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Tokens.Watch.stackCardGap),
            ) {
                CircularProgressIndicator()
                Text(text = stringResource(progress), textAlign = TextAlign.Center)
            }
        }
    }
    (step as? PlaceStep.Locating)?.let { locating ->
        KeepScreenOn()
        Locating(progress = locating.progress, onSaveNow = session::saveNow, onCancel = session::stop)
    }

    val context = LocalContext.current
    val glyph = remember(context) { GlyphVectors.firstOf(context, listOf(PLACE_GLYPH), Tokens.Watch.glyph) }
    Explanation(visible = step == PlaceStep.Explaining, glyph = glyph, onAllow = onAllow, onRefuse = session::refuse)

    val settings = rememberLast(step as? PlaceStep.NeedsSettings)
    val (settingsTitle, settingsText) = if (settings?.approximateOnly == true) {
        R.string.place_settings_approximate_title to R.string.place_settings_approximate_text
    } else {
        R.string.place_settings_denied_title to R.string.place_settings_denied_text
    }
    AlertDialog(
        visible = step is PlaceStep.NeedsSettings,
        onDismissRequest = session::dismiss,
        edgeButton = {
            AlertDialogDefaults.EdgeButton(onClick = onSettings) {
                Text(text = stringResource(R.string.place_settings_open))
            }
        },
        icon = { glyph?.let { Icon(imageVector = it, contentDescription = null) } },
        title = { Text(text = stringResource(settingsTitle), textAlign = TextAlign.Center) },
        text = { Text(text = stringResource(settingsText), textAlign = TextAlign.Center) },
    )

    val done = rememberLast(step as? PlaceStep.Done)
    val doneText = done?.accuracyMeters
        ?.let { stringResource(R.string.place_done_accuracy, it) }
        ?: stringResource(R.string.place_done)
    val doneStyle = ConfirmationDialogDefaults.curvedTextStyle
    SuccessConfirmationDialog(
        visible = step is PlaceStep.Done,
        onDismissRequest = session::dismiss,
        curvedText = { confirmationDialogCurvedText(doneText, doneStyle) },
    )

    FailureDialog(visible = step is PlaceStep.Failed, failure = failure, onDismiss = session::dismiss)
}

// The explanation runs longer than a round screen, where a pair of buttons would sit below the fold
// until scrolled; the edge button stays at the bottom edge, and swiping back refuses.
@Composable
private fun Explanation(visible: Boolean, glyph: ImageVector?, onAllow: () -> Unit, onRefuse: () -> Unit) {
    AlertDialog(
        visible = visible,
        onDismissRequest = onRefuse,
        edgeButton = {
            AlertDialogDefaults.EdgeButton(onClick = onAllow) {
                Text(text = stringResource(R.string.place_permission_continue))
            }
        },
        icon = { glyph?.let { Icon(imageVector = it, contentDescription = null) } },
        title = { Text(text = stringResource(R.string.place_permission_title), textAlign = TextAlign.Center) },
        text = { Text(text = stringResource(R.string.place_permission_text), textAlign = TextAlign.Center) },
    )
}

// Save now waits, greyed out, for a fix precise enough to be saved; Cancel gives the search up, as
// swiping back does. A list, so the largest font scrolls rather than slides under the edge button.
@Composable
private fun Locating(progress: FixProgress, onSaveNow: () -> Unit, onCancel: () -> Unit) {
    val columnState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    ScreenScaffold(
        scrollState = columnState,
        edgeButton = { SaveNowButton(columnState, enabled = progress.usable, onSaveNow = onSaveNow) },
    ) { padding ->
        TransformingLazyColumn(
            state = columnState,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(Tokens.Watch.gap, Alignment.CenterVertically),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Text(text = stringResource(R.string.place_locating), textAlign = TextAlign.Center)
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                    horizontalArrangement = Arrangement.spacedBy(Tokens.Watch.gap, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator()
                    progress.accuracyMeters?.let { meters ->
                        Text(
                            text = stringResource(R.string.place_accuracy, meters),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CompactButton(onClick = onCancel, colors = ButtonDefaults.filledTonalButtonColors()) {
                        Text(text = stringResource(R.string.place_cancel))
                    }
                }
            }
        }
    }
}

@Composable
private fun SaveNowButton(columnState: TransformingLazyColumnState, enabled: Boolean, onSaveNow: () -> Unit) {
    EdgeButton(
        onClick = onSaveNow,
        enabled = enabled,
        modifier = Modifier.scrollable(
            columnState,
            orientation = Orientation.Vertical,
            reverseDirection = true,
            overscrollEffect = rememberOverscrollEffect(),
        ),
    ) {
        Text(text = stringResource(R.string.place_save_now))
    }
}

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

private const val PLACE_GLYPH = "map-marker-outline"
