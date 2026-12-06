package app.cue.launcher.tv.home

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.tv.R
import app.cue.launcher.tv.manage.PinCheck
import app.cue.launcher.tv.manage.PinGateView
import app.cue.launcher.tv.manage.PinStage
import app.cue.launcher.tv.manage.PinStep
import app.cue.launcher.tv.manage.TvManage
import app.cue.launcher.tv.manage.firstPinStage
import app.cue.launcher.tv.manage.pinStep
import kotlinx.coroutines.launch

// The listener phones connect to runs only while the screen is started, and only while a phone is
// paired or the code page is open; the stop closes it with every connection.
@Composable
internal fun ManageEffect(manage: TvManage) {
    val wanted by manage.wanted.collectAsStateWithLifecycle(false)
    LifecycleStartEffect(manage, wanted) {
        if (wanted) manage.start()
        onStopOrDispose { manage.stop() }
    }
}

// A child's profile: the parent PIN chosen the first time, asked for after.
@Composable
internal fun ColumnScope.PinPage(
    state: TvHomeState,
    manage: TvManage,
    gate: PinGateView,
    first: FocusRequester,
    active: Boolean,
    onUnlocked: () -> Unit,
) {
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var stage by remember { mutableStateOf(firstPinStage(gate.hasPin)) }
    // Not saveable: a PIN must never reach the instance-state Bundle.
    val draft = remember(stage) { TextFieldState() }
    FocusOnShow(stage, active, first)
    fun toast(id: Int) = state.toast.show(resources.getString(id))
    fun submit() {
        val (next, step) = pinStep(stage, draft.text.toString())
        stage = next
        when (step) {
            PinStep.Invalid -> toast(R.string.tv_toast_pin_invalid)
            PinStep.Mismatch -> toast(R.string.tv_toast_pin_mismatch)
            PinStep.AskAgain -> Unit
            is PinStep.Store -> scope.launch {
                if (manage.createPin(step.pin)) onUnlocked() else toast(R.string.tv_toast_pin_failed)
            }
            is PinStep.Check -> scope.launch {
                draft.clearText()
                pinCheckToast(manage.checkPin(step.pin))?.let(::toast) ?: onUnlocked()
            }
        }
    }
    val (title, description) = pinTexts(stage)
    PanelHeader(stringResource(R.string.tv_settings_manage), stringResource(title))
    Description(stringResource(description))
    SecretField(
        draft = draft,
        placeholder = stringResource(R.string.tv_manage_pin_placeholder),
        keyboardType = KeyboardType.NumberPassword,
        onDone = ::submit,
        modifier = Modifier.focusRequester(first),
    )
    SettingsRow(label = stringResource(R.string.tv_manage_pin_continue), onClick = ::submit)
    BackRow(state)
}

private fun pinTexts(stage: PinStage): Pair<Int, Int> = when (stage) {
    PinStage.Choose -> R.string.tv_manage_pin_choose to R.string.tv_manage_pin_choose_description
    is PinStage.Repeat -> R.string.tv_manage_pin_repeat to R.string.tv_manage_pin_repeat_description
    PinStage.Enter -> R.string.tv_manage_pin_enter to R.string.tv_manage_pin_enter_description
}

// Null for the right PIN.
private fun pinCheckToast(check: PinCheck): Int? = when (check) {
    PinCheck.Right -> null
    PinCheck.Wrong -> R.string.tv_toast_pin_wrong
    is PinCheck.Locked -> R.string.tv_toast_pin_locked
    PinCheck.Unreadable -> R.string.tv_toast_pin_unreadable
}
