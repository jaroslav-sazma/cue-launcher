package app.cue.launcher.feature.reader

import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import app.cue.launcher.R
import app.cue.launcher.data.reader.web.WebScreen
import app.cue.launcher.designsystem.MediumFilledButton

// The view is the controller's, which makes and destroys it with the screen's start and stop.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WebTabPane(web: WebTabController, ui: WebUi, modifier: Modifier = Modifier) {
    BackHandler(enabled = ui.canGoBack || ui.overPage) { web.goBack() }
    // Registered later, so it comes first while a video is full screen.
    BackHandler(enabled = ui.fullscreen) { web.exitFullscreen() }
    val ground = MaterialTheme.colorScheme.scrim.toArgb()
    SideEffect { web.videoGround = ground }
    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            factory = { context -> FrameLayout(context).also(web::container) },
            onRelease = web::release,
            modifier = Modifier.fillMaxSize(),
        )
        if (ui.screen != WebScreen.PAGE) {
            WebNotice(
                screen = ui.screen,
                onAction = if (ui.screen == WebScreen.INSECURE) web::leaveInsecure else web::retry,
                modifier = Modifier.fillMaxSize(),
            )
        }
        val motion = MaterialTheme.motionScheme
        AnimatedVisibility(
            visible = ui.loading && ui.screen == WebScreen.PAGE,
            enter = fadeIn(motion.defaultEffectsSpec()),
            exit = fadeOut(motion.defaultEffectsSpec()),
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
        ) {
            LinearWavyProgressIndicator(
                progress = { ui.progress / FULL_PROGRESS },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun WebNotice(screen: WebScreen, onAction: () -> Unit, modifier: Modifier = Modifier) {
    val notice = WebNoticeText.of(screen)
    BoxWithConstraints(modifier.background(readerScreen)) {
        EmptyState(
            glyph = notice.glyph,
            title = stringResource(notice.title),
            body = stringResource(notice.body),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .fillMaxWidth()
                .heightIn(min = maxHeight),
        ) { each ->
            MediumFilledButton(label = stringResource(notice.action), onClick = onAction, modifier = each)
        }
    }
}

internal class WebNoticeText(
    val glyph: String,
    @param:StringRes val title: Int,
    @param:StringRes val body: Int,
    @param:StringRes val action: Int,
) {
    companion object {
        fun of(screen: WebScreen): WebNoticeText = when (screen) {
            WebScreen.OFFLINE ->
                WebNoticeText("wifi-off", R.string.reader_web_offline_title, R.string.reader_web_offline_body, RETRY)
            WebScreen.INSECURE -> WebNoticeText(
                "shield-off-outline",
                R.string.reader_web_insecure_title,
                R.string.reader_web_insecure_body,
                R.string.reader_back,
            )
            WebScreen.CRASHED ->
                WebNoticeText("web-off", R.string.reader_web_crashed_title, R.string.reader_web_crashed_body, RETRY)
            WebScreen.FAILED, WebScreen.PAGE ->
                WebNoticeText("web-remove", R.string.reader_web_failed_title, R.string.reader_web_failed_body, RETRY)
        }

        private val RETRY = R.string.reader_try_again
    }
}

private const val FULL_PROGRESS = 100f
