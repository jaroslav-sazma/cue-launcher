package app.cue.launcher.watch.home

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.activity.compose.ReportDrawnWhen
import androidx.annotation.StringRes
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ConfirmationDialogDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FailureConfirmationDialog
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OpenOnPhoneDialog
import androidx.wear.compose.material3.OpenOnPhoneDialogDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.confirmationDialogCurvedText
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.openOnPhoneDialogCurvedText
import app.cue.launcher.watch.R
import app.cue.launcher.watch.datalayer.PhoneHaStates
import app.cue.launcher.watch.datalayer.PhoneLink
import app.cue.launcher.watch.datalayer.PhoneState
import app.cue.launcher.watch.datalayer.WatchContentStore
import app.cue.launcher.watch.stack.LIVE_FAST_MILLIS
import app.cue.launcher.watch.stack.LocalShimmer
import app.cue.launcher.watch.stack.StackButton
import app.cue.launcher.watch.stack.StackCard
import app.cue.launcher.watch.stack.StackRequest
import app.cue.launcher.watch.stack.StackScreen
import app.cue.launcher.watch.stack.withLive
import app.cue.launcher.wearcontract.PeerCompatibility
import app.cue.launcher.wearcontract.WearProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private enum class Notice { NONE, ON_PHONE, PHONE_UNREACHABLE, STORE_MISSING }

private class HomeText(@StringRes val title: Int, @StringRes val body: Int)

private class HomeAction(@StringRes val label: Int, val run: suspend () -> Notice)

// The phone is looked for each time the app comes to the front, and the search ends with onStop. With
// a phone that runs Cue: the screen is the stack: first its skeleton until the phone answers after
// the launch animation (StartGate), or the stored stack marked as last known; a connected phone's
// answer less than a minute old is taken as it is (startPlanOf), and a recreation keeps what it showed
// (HomeModel). As the screen comes back on with a connected phone, the phone is asked whether its
// content changed (FollowScreenOn). With no phone at all, a remembered place that Maps here can walk
// to still shows, with the search for the phone a button away. While a connected phone's stack shows
// a Home Assistant state on screen and the screen is on, the phone is asked for the states
// (LiveFollow), until onStop or the screen going off; a tap on such a card asks every second for a
// while (fastUntil, which the tap's answer moves on too). entered says the launch animation of this
// start is over.
@Suppress("LongParameterList", "LongMethod")
@Composable
fun WatchHome(
    model: HomeModel,
    phoneLink: PhoneLink,
    store: WatchContentStore,
    haStates: PhoneHaStates,
    requests: StateFlow<StackRequest>,
    fastUntil: MutableStateFlow<Long>,
    entered: StateFlow<Boolean>,
    onTap: (StackCard, StackButton) -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var notice by remember { mutableStateOf(Notice.NONE) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val shown by model.view.collectAsStateWithLifecycle()
    val shimmer by entered.collectAsStateWithLifecycle()
    val skeleton by model.skeleton.collectAsStateWithLifecycle()
    val cards by model.cards.collectAsStateWithLifecycle()
    val offline by model.offline.collectAsStateWithLifecycle()
    // Each answer is a new instance; what it shows is equal for one that repeats the last.
    val liveStates by model.live.collectAsStateWithLifecycle()
    val liveShown = remember(liveStates) { liveStates?.shown() }
    val request by requests.collectAsStateWithLifecycle()

    FollowPhone(model, phoneLink, store, entered, attempt)
    val state = (shown as? StartView.Answered)?.state ?: PhoneState.Checking
    val node = (state as? PhoneState.Connected)?.nodeId
    val screenOn = rememberScreenOn()
    FollowScreenOn(phoneLink, node, screenOn)
    val anyLive = remember(cards) { cards.orEmpty().any(StackCard::haLive) }
    val following = node != null && screenOn && anyLive && shimmer
    FollowLive(model, haStates, node.takeIf { screenOn && anyLive }, entered, fastUntil)

    val action = remember(state, phoneLink) { actionFor(state, phoneLink, context) { attempt++ } }
    val onAction: (suspend () -> Notice) -> Unit = { run -> scope.launch { notice = run() } }
    val onRetry = action?.let { home -> { onAction(home.run) } }
    val onCardTap: (StackCard, StackButton) -> Unit = { card, button ->
        if (card.haLive) fastUntil.value = SystemClock.elapsedRealtime() + LIVE_FAST_MILLIS
        onTap(card, button)
    }
    val onVisible: (Set<String>) -> Unit = { model.visible.value = it }
    val templates = skeleton.orEmpty()
    val screen = homeScreenOf(shown, cards, templates, offline)
    ReportDrawnWhen { drawnAfterStart(screen, shown) }
    AppScaffold {
        CompositionLocalProvider(LocalShimmer provides shimmer) {
            when (screen) {
                is HomeScreen.Stack -> {
                    val stack = remember(screen.cards, liveShown, following) {
                        screen.cards?.withLive(liveShown, following)
                    }
                    StackScreen(
                        cards = stack,
                        request = request,
                        onTap = onCardTap,
                        skeleton = templates,
                        lastKnown = screen.lastKnown,
                        onRetry = onRetry?.takeIf { screen.retry },
                        onVisible = onVisible,
                    )
                }
                is HomeScreen.Offline ->
                    StackScreen(screen.cards, request, onTap, offline = true, onRetry = onRetry)
                is HomeScreen.Phone -> PhoneScreen(textFor(screen.state), action, onAction)
            }
        }
    }
    NoticeDialogs(notice) { notice = Notice.NONE }
}

@Composable
private fun PhoneScreen(text: HomeText, action: HomeAction?, onAction: (suspend () -> Notice) -> Unit) {
    val columnState = rememberTransformingLazyColumnState()
    if (action == null) {
        ScreenScaffold(scrollState = columnState) { padding -> HomeColumn(columnState, padding, text) }
        return
    }
    ScreenScaffold(
        scrollState = columnState,
        edgeButton = {
            EdgeButton(
                onClick = { onAction(action.run) },
                modifier = Modifier.scrollable(
                    columnState,
                    orientation = Orientation.Vertical,
                    reverseDirection = true,
                    overscrollEffect = rememberOverscrollEffect(),
                ),
            ) {
                Text(text = stringResource(action.label))
            }
        },
    ) { padding -> HomeColumn(columnState, padding, text) }
}

@Composable
private fun NoticeDialogs(notice: Notice, onDismiss: () -> Unit) {
    val onPhone = OpenOnPhoneDialogDefaults.text
    val onPhoneStyle = OpenOnPhoneDialogDefaults.curvedTextStyle
    OpenOnPhoneDialog(
        visible = notice == Notice.ON_PHONE,
        onDismissRequest = onDismiss,
        curvedText = { openOnPhoneDialogCurvedText(onPhone, onPhoneStyle) },
    )
    val failure = when (notice) {
        Notice.PHONE_UNREACHABLE -> stringResource(R.string.phone_unreachable)
        Notice.STORE_MISSING -> stringResource(R.string.store_missing)
        else -> ""
    }
    val failureStyle = ConfirmationDialogDefaults.curvedTextStyle
    FailureConfirmationDialog(
        visible = notice == Notice.PHONE_UNREACHABLE || notice == Notice.STORE_MISSING,
        onDismissRequest = onDismiss,
        curvedText = { confirmationDialogCurvedText(failure, failureStyle) },
    )
}

@Composable
private fun HomeColumn(
    columnState: TransformingLazyColumnState,
    contentPadding: PaddingValues,
    text: HomeText,
) {
    val transformationSpec = rememberTransformationSpec()
    TransformingLazyColumn(
        state = columnState,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.Center,
    ) {
        item {
            ListHeader(
                modifier = Modifier
                    .fillMaxWidth()
                    .transformedHeight(this, transformationSpec)
                    .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                transformation = SurfaceTransformation(transformationSpec),
            ) {
                Text(text = stringResource(text.title), textAlign = TextAlign.Center)
            }
        }
        item {
            Text(
                text = stringResource(text.body),
                modifier = Modifier
                    .fillMaxWidth()
                    .transformedHeight(this, transformationSpec),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun textFor(state: PhoneState): HomeText = when (state) {
    PhoneState.Checking -> HomeText(R.string.main_title, R.string.phone_checking)
    is PhoneState.Connected -> HomeText(R.string.main_title, R.string.main_empty)
    PhoneState.NotConnected -> HomeText(R.string.phone_not_connected_title, R.string.phone_not_connected_text)
    is PhoneState.AppMissing -> if (state.certain) {
        HomeText(R.string.phone_missing_title, R.string.phone_missing_text)
    } else {
        HomeText(R.string.phone_silent_title, R.string.phone_silent_text)
    }
    is PhoneState.Mismatch -> if (state.compatibility == PeerCompatibility.SELF_OUTDATED) {
        HomeText(R.string.watch_outdated_title, R.string.watch_outdated_text)
    } else {
        HomeText(R.string.phone_outdated_title, R.string.phone_outdated_text)
    }
}

// A phone that let the hello time out may run Cue: all the same: it is asked again rather than
// offered the install.
private fun actionFor(state: PhoneState, phoneLink: PhoneLink, context: Context, retry: () -> Unit): HomeAction? {
    val again = HomeAction(R.string.action_retry) {
        retry()
        Notice.NONE
    }
    return when (state) {
        PhoneState.Checking, is PhoneState.Connected -> null
        PhoneState.NotConnected -> again
        is PhoneState.AppMissing ->
            if (state.certain) storeOnPhone(R.string.action_install_on_phone, state.nodeId, phoneLink) else again
        is PhoneState.Mismatch -> if (state.compatibility == PeerCompatibility.SELF_OUTDATED) {
            HomeAction(R.string.action_open_store) { openStoreHere(context) }
        } else {
            storeOnPhone(R.string.action_update_on_phone, state.nodeId, phoneLink)
        }
    }
}

private fun storeOnPhone(@StringRes label: Int, nodeId: String, phoneLink: PhoneLink) = HomeAction(label) {
    if (phoneLink.openStoreOnPhone(nodeId)) Notice.ON_PHONE else Notice.PHONE_UNREACHABLE
}

private fun openStoreHere(context: Context): Notice = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, WearProtocol.STORE_URI.toUri()))
    Notice.NONE
} catch (_: ActivityNotFoundException) {
    Notice.STORE_MISSING
}
