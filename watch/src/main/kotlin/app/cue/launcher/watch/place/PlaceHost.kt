package app.cue.launcher.watch.place

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.ConfirmationDialogDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.SuccessConfirmationDialog
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.confirmationDialogCurvedText
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.watch.R
import app.cue.launcher.watch.glyph.GlyphVectors
import app.cue.launcher.watch.tap.FailureDialog
import app.cue.launcher.watch.tap.rememberLast

// The progress while the phone is asked and the fix is read, the reason for the location before the
// system's prompt, the way to the settings when no prompt can help, and the dialog that ends it.
// The screen stays on while the fix is read, which can take up to twenty seconds, so the wrist
// going down does not give it up.
@Composable
fun PlaceHost(session: PlaceSession, onAllow: () -> Unit, onSettings: () -> Unit) {
    val step by session.step.collectAsStateWithLifecycle()
    val failure = rememberLast((step as? PlaceStep.Failed)?.reason)

    val progress = when (step) {
        PlaceStep.Checking -> R.string.place_checking
        PlaceStep.Locating -> R.string.place_locating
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

    val doneText = stringResource(R.string.place_done)
    val doneStyle = ConfirmationDialogDefaults.curvedTextStyle
    SuccessConfirmationDialog(
        visible = step == PlaceStep.Done,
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

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

private const val PLACE_GLYPH = "map-marker-outline"
