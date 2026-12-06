package app.cue.launcher.feature.settings.tv

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import app.cue.launcher.R
import app.cue.launcher.designsystem.DetailPaneScaffold
import app.cue.launcher.designsystem.Message
import app.cue.launcher.designsystem.Note
import app.cue.launcher.designsystem.SectionLabel
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.feature.scenarios.JitPermission
import app.cue.launcher.feature.scenarios.JitRequirement
import app.cue.launcher.feature.scenarios.builder.rememberRequirementResolver
import app.cue.launcher.feature.settings.SettingsGrantRequest
import app.cue.launcher.system.tvmanage.PairingOffer
import app.cue.launcher.system.tvmanage.TvPairResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// The code is scanned, or typed in where there is no camera or no permission for it: either way the
// same URI, checked as untrusted input, and paired with over the network only once it is a whole one.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TvPairScreen(onClose: () -> Unit, onPaired: (pairId: String) -> Unit, modifier: Modifier = Modifier) {
    val management = rememberTvManagement()
    val scope = rememberStartedScope()
    val (granted, localNetworkRequest) = rememberTvLocalNetwork()
    // Trap: the code carries the pairing secret, so it is never put into the saved instance state.
    var text by remember { mutableStateOf("") }
    var scanned by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf<Job?>(null) }
    var failure by remember { mutableStateOf<TvPairResult?>(null) }
    val offer = remember(text) { PairingOffer.parse(text) }

    val pair: () -> Unit = {
        val code = offer
        if (code != null && pairing == null) {
            failure = null
            pairing = scope.launch {
                try {
                    when (val result = management.pair(code)) {
                        is TvPairResult.Paired -> onPaired(result.pairId)
                        else -> {
                            failure = result
                            // The scanner comes back for the code the TV shows next.
                            scanned = false
                        }
                    }
                } finally {
                    pairing = null
                }
            }
        }
    }

    DetailPaneScaffold(title = stringResource(R.string.tv_pair_title), onBack = onClose, modifier = modifier) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Tokens.Settings.rowGap),
        ) {
            Note(text = stringResource(R.string.tv_pair_intro))
            localNetworkRequest()
            if (!scanned) {
                CodeScanner(onCode = { value ->
                    if (PairingOffer.parse(value) != null) {
                        text = value
                        scanned = true
                    }
                })
            }
            SectionLabel(title = stringResource(R.string.tv_pair_manual))
            CodeField(text = text, offer = offer, onText = { text = it.take(MAX_CODE_CHARS) })
            failure?.let { Message(text = stringResource(pairResultText(it))) }
            PairButtons(
                pairing = pairing != null,
                enabled = offer != null && granted,
                onPair = pair,
                onCancel = { pairing?.cancel() },
            )
        }
    }
}

@Composable
private fun CodeField(text: String, offer: PairingOffer?, onText: (String) -> Unit) {
    OutlinedTextField(
        value = text,
        onValueChange = onText,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Settings.surfacePadding),
        label = { Text(text = stringResource(R.string.tv_pair_manual_label)) },
        supportingText = {
            Text(
                text = when {
                    offer != null -> stringResource(R.string.tv_pair_found, offer.tvName, offer.profileName)
                    text.isNotBlank() -> stringResource(R.string.tv_pair_invalid)
                    else -> stringResource(R.string.tv_pair_manual_hint)
                },
            )
        },
        isError = text.isNotBlank() && offer == null,
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Done,
        ),
        minLines = 2,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PairButtons(pairing: Boolean, enabled: Boolean, onPair: () -> Unit, onCancel: () -> Unit) {
    Row(
        modifier = Modifier.padding(horizontal = Tokens.Settings.surfacePadding),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Settings.fieldGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (pairing) {
            LoadingIndicator()
            Text(text = stringResource(R.string.tv_pair_working))
            OutlinedButton(onClick = onCancel, shapes = ButtonDefaults.shapes()) {
                Text(text = stringResource(R.string.tv_cancel))
            }
        } else {
            Button(onClick = onPair, shapes = ButtonDefaults.shapes(), enabled = enabled) {
                Text(text = stringResource(R.string.tv_pair_button))
            }
        }
    }
}

// Asked for when the user wants to scan, never on opening; a refusal leaves the typed code.
@Composable
private fun CodeScanner(onCode: (String) -> Unit) {
    val context = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    var wanted by rememberSaveable { mutableStateOf(false) }
    val permissions = rememberRequirementResolver { if (it == JitPermission.CAMERA) denied = true }
    val granted = remember(permissions.tick) { cameraGranted(context) }
    if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) return
    SectionLabel(title = stringResource(R.string.tv_pair_scan))
    when {
        granted && wanted -> {
            QrScanner(onCode = onCode)
            Note(text = stringResource(R.string.tv_pair_camera_note))
        }
        granted -> OutlinedButton(
            onClick = { wanted = true },
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.padding(horizontal = Tokens.Settings.surfacePadding),
        ) {
            Text(text = stringResource(R.string.tv_pair_scan))
        }
        else -> SettingsGrantRequest(
            action = stringResource(R.string.tv_pair_camera_grant),
            onGrant = {
                wanted = true
                permissions.resolve(JitRequirement.Grant(JitPermission.CAMERA))
            },
            note = stringResource(R.string.tv_pair_camera_note),
            message = if (denied) stringResource(R.string.tv_pair_camera_denied) else null,
        )
    }
}

private fun cameraGranted(context: Context): Boolean =
    context.checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private const val MAX_CODE_CHARS = 2048
