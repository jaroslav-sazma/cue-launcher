package app.cue.launcher.tv.home

import androidx.annotation.StringRes
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens

internal data class AccentChoice(val rgb: Int, @param:StringRes val name: Int)

private val accentNames = listOf(
    R.string.tv_accent_warm_white,
    R.string.tv_accent_teal,
    R.string.tv_accent_blue,
    R.string.tv_accent_lavender,
    R.string.tv_accent_pink,
    R.string.tv_accent_coral,
    R.string.tv_accent_amber,
    R.string.tv_accent_green,
)

// zip drops whatever has no partner: a swatch added to the palette needs its name here as well.
internal val accentChoices = TvTokens.Accent.PALETTE.zip(accentNames, ::AccentChoice)
