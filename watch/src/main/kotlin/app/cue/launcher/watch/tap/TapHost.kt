package app.cue.launcher.watch.tap

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.ConfirmationDialog
import androidx.wear.compose.material3.ConfirmationDialogDefaults
import androidx.wear.compose.material3.OpenOnPhoneDialog
import androidx.wear.compose.material3.OpenOnPhoneDialogDefaults
import androidx.wear.compose.material3.SuccessConfirmationDialog
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.confirmationDialogCurvedText
import androidx.wear.compose.material3.openOnPhoneDialogCurvedText
import app.cue.launcher.watch.R
import app.cue.launcher.watch.datalayer.TapFailure

// The dialogs of a tap, each kept composed so it animates out with what it last showed. The
// confirmation is Wear's AlertDialog, which answers the one-handed gestures by itself: a double
// pinch presses its confirm button, a turn of the wrist dismisses it, and the confirm button turns
// into the gesture's hint where the watch detects it (the system caps how often); the touch buttons
// stay for a watch without them. No text hint: no feature flag tells such a watch apart. While the
// phone is asked, a progress indicator shows, over the list too.
@Composable
fun TapHost(session: TapSession) {
    val step by session.step.collectAsStateWithLifecycle()
    val asking = rememberLast(step as? TapStep.Confirming)
    val failure = rememberLast((step as? TapStep.Failed)?.reason)

    if (step == TapStep.Sending) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }

    AlertDialog(
        visible = step is TapStep.Confirming,
        onDismissRequest = session::dismiss,
        confirmButton = { AlertDialogDefaults.ConfirmButton(onClick = session::confirm) },
        title = {
            val question = asking?.question
            val named = question?.label ?: question?.title?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.tap_confirm_unnamed)
            Text(
                text = stringResource(R.string.tap_confirm_question, named),
                textAlign = TextAlign.Center,
            )
        },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = session::dismiss) },
        text = {
            val question = asking?.question
            question?.title?.takeIf { question.label != null }?.let { Text(text = it, textAlign = TextAlign.Center) }
        },
    )

    val doneStyle = ConfirmationDialogDefaults.curvedTextStyle
    val doneText = stringResource(R.string.tap_done)
    SuccessConfirmationDialog(
        visible = step == TapStep.Done,
        onDismissRequest = session::dismiss,
        curvedText = { confirmationDialogCurvedText(doneText, doneStyle) },
    )

    val onPhone = OpenOnPhoneDialogDefaults.text
    val onPhoneStyle = OpenOnPhoneDialogDefaults.curvedTextStyle
    OpenOnPhoneDialog(
        visible = step == TapStep.OnPhone,
        onDismissRequest = session::dismiss,
        curvedText = { openOnPhoneDialogCurvedText(onPhone, onPhoneStyle) },
    )

    FailureDialog(visible = step is TapStep.Failed, failure = failure, onDismiss = session::dismiss)
}

// Linear rather than curved text: a reason is a sentence.
@Composable
internal fun FailureDialog(visible: Boolean, failure: TapFailure?, onDismiss: () -> Unit) {
    ConfirmationDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        text = { Text(text = failure?.let { stringResource(messageOf(it)) }.orEmpty(), textAlign = TextAlign.Center) },
        colors = ConfirmationDialogDefaults.failureColors(),
    ) {
        // The connection icon is a phone crossed out: only for what the phone could not be asked to do.
        if (failure == TapFailure.PHONE_AWAY || failure == TapFailure.OPEN_PHONE) {
            ConfirmationDialogDefaults.ConnectionFailureIcon()
        } else {
            ConfirmationDialogDefaults.GenericFailureIcon()
        }
    }
}

@Composable
internal fun <T : Any> rememberLast(value: T?): T? {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    @Suppress("UNCHECKED_CAST")
    return last[0] as T?
}

@StringRes
@Suppress("CyclomaticComplexMethod")
internal fun messageOf(failure: TapFailure): Int = when (failure) {
    TapFailure.PHONE_AWAY -> R.string.tap_failed_phone_away
    TapFailure.UNAVAILABLE -> R.string.tap_failed_unavailable
    TapFailure.STALE -> R.string.tap_failed_stale
    TapFailure.OPEN_PHONE -> R.string.tap_failed_open_phone
    TapFailure.HA_NOT_CONFIGURED -> R.string.tap_failed_ha_not_configured
    TapFailure.HA_UNREACHABLE -> R.string.tap_failed_ha_unreachable
    TapFailure.HA_REJECTED -> R.string.tap_failed_ha_rejected
    TapFailure.HA_TIMEOUT -> R.string.tap_failed_ha_timeout
    TapFailure.MAC_NOT_PAIRED -> R.string.tap_failed_mac_not_paired
    TapFailure.MAC_UNREACHABLE -> R.string.tap_failed_mac_unreachable
    TapFailure.LOCATION_OFF -> R.string.tap_failed_location_off
    TapFailure.PLACE_NOT_FOUND -> R.string.tap_failed_place_not_found
    TapFailure.PLACE_NOT_AWAITED -> R.string.place_failed_not_awaited
    TapFailure.LOCATION_DENIED -> R.string.place_failed_denied
    TapFailure.WATCH_LOCATION_OFF -> R.string.place_failed_location_off
    TapFailure.WATCH_PLACE_NOT_FOUND -> R.string.place_failed_not_found
    TapFailure.WATCH_PLACE_IMPRECISE -> R.string.place_failed_imprecise
    TapFailure.TARGET_MISSING -> R.string.tap_failed_missing
    TapFailure.TIMEOUT -> R.string.tap_failed_timeout
    TapFailure.NO_SCREEN_LOCK -> R.string.tap_failed_no_screen_lock
    TapFailure.FAILED -> R.string.tap_failed
}
