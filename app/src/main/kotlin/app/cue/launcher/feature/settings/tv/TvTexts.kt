package app.cue.launcher.feature.settings.tv

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.cue.launcher.R
import app.cue.launcher.data.tv.PairedTv
import app.cue.launcher.data.tv.TvChip
import app.cue.launcher.data.tv.TvKeyStatus
import app.cue.launcher.system.tvmanage.TvCallResult
import app.cue.launcher.system.tvmanage.TvPairResult
import app.cue.launcher.system.tvmanage.TvReach
import app.cue.launcher.system.tvmanage.TvSyncFlow
import java.util.Locale

@StringRes
internal fun chipText(chip: TvChip): Int = when (chip) {
    TvChip.SYNCED -> R.string.tv_chip_synced
    TvChip.PENDING -> R.string.tv_chip_pending
    TvChip.CONFLICT -> R.string.tv_chip_conflict
    TvChip.REFUSED -> R.string.tv_chip_refused
    TvChip.FORGOTTEN -> R.string.tv_chip_forgotten
}

@StringRes
internal fun statusText(tv: PairedTv): Int = when (tv.chip) {
    TvChip.SYNCED -> R.string.tv_status_synced
    TvChip.PENDING -> if (tv.base == null) R.string.tv_status_never else R.string.tv_status_pending
    TvChip.CONFLICT -> R.string.tv_status_conflict
    TvChip.REFUSED -> R.string.tv_status_refused
    TvChip.FORGOTTEN -> R.string.tv_status_forgotten
}

@Composable
internal fun reachText(tv: PairedTv, reach: TvReach?): String = when (reach) {
    TvReach.CHECKING -> stringResource(R.string.tv_reach_checking)
    TvReach.REACHABLE -> stringResource(R.string.tv_reach_reachable)
    TvReach.UNREACHABLE -> stringResource(R.string.tv_reach_unreachable)
    TvReach.MISMATCH -> stringResource(R.string.tv_reach_mismatch)
    TvReach.NO_LOCAL_NETWORK -> stringResource(R.string.tv_reach_no_network)
    null -> tv.lastContact?.let {
        stringResource(R.string.tv_last_contact, DateUtils.getRelativeTimeSpanString(it).toString())
    } ?: stringResource(R.string.tv_never_contact)
}

@StringRes
internal fun pairResultText(result: TvPairResult): Int = when (result) {
    is TvPairResult.Paired -> R.string.tv_pair_working
    TvPairResult.Expired -> R.string.tv_pair_expired
    TvPairResult.Full -> R.string.tv_pair_full
    TvPairResult.Failed -> R.string.tv_pair_failed
    TvPairResult.Unreachable -> R.string.tv_pair_unreachable
    TvPairResult.Mismatch -> R.string.tv_pair_mismatch
    TvPairResult.NotSealed -> R.string.tv_pair_not_sealed
    TvPairResult.NoLocalNetwork -> R.string.tv_local_network_denied
}

@StringRes
internal fun syncResultText(push: TvSyncFlow.Push?, reach: TvReach?): Int = when {
    push == TvSyncFlow.Push.APPLIED -> R.string.tv_sync_applied
    push == TvSyncFlow.Push.CONFLICT -> R.string.tv_chip_conflict
    push == TvSyncFlow.Push.REFUSED -> R.string.tv_chip_refused
    push == TvSyncFlow.Push.NONE -> R.string.tv_sync_synced
    reach == TvReach.MISMATCH -> R.string.tv_reach_mismatch
    reach == TvReach.NO_LOCAL_NETWORK -> R.string.tv_local_network_denied
    else -> R.string.tv_sync_unreachable
}

// The parts TvConfigChecks names, as the profile's screen calls them.
@StringRes
internal fun problemText(problem: String): Int = when (problem) {
    "scenes" -> R.string.tv_section_scenes
    "dock" -> R.string.tv_section_dock
    else -> R.string.tv_look_accent
}

@StringRes
internal fun callResultText(result: TvCallResult): Int = when (result) {
    TvCallResult.DONE -> R.string.tv_sync_applied
    TvCallResult.UNREACHABLE -> R.string.tv_call_unreachable
    TvCallResult.FORGOTTEN -> R.string.tv_chip_forgotten
    TvCallResult.MISMATCH -> R.string.tv_reach_mismatch
    TvCallResult.UNKNOWN_SCENE -> R.string.tv_call_unknown_scene
    TvCallResult.NOT_SWITCHABLE -> R.string.tv_call_not_switchable
    TvCallResult.FAILED -> R.string.tv_call_failed
    TvCallResult.NO_LOCAL_NETWORK -> R.string.tv_local_network_denied
}

@StringRes
internal fun keyStatusText(status: TvKeyStatus): Int = when (status) {
    TvKeyStatus.UNSET -> R.string.tv_news_key_unset
    TvKeyStatus.USABLE -> R.string.tv_news_key_usable
    TvKeyStatus.REJECTED -> R.string.tv_news_key_rejected
    TvKeyStatus.UNREADABLE -> R.string.tv_news_key_unreadable
}

// Country names in the phone's language; the code itself where the platform knows no name.
internal fun countryName(code: String, locale: Locale): String {
    val region = code.uppercase(Locale.ROOT)
    return Locale.Builder().setRegion(region).build().getDisplayCountry(locale).ifEmpty { region }
}
