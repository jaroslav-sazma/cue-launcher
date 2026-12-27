package app.cue.launcher.feature.reader

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import app.cue.launcher.data.reader.db.ReaderDao
import app.cue.launcher.data.reader.icons.IconOwner
import app.cue.launcher.designsystem.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

// Asked for only once an icon is on screen, and once per start of the screen; the fetcher itself
// decides whether it is due again. A tab's icon is on screen as long as the tab is in the bar.
@Stable
class SiteIcons(private val dao: ReaderDao, private val session: ReaderSession) {

    val stamps: Flow<Map<IconOwner, Long?>> =
        combine(dao.observeFeedIconStamps(), dao.observeTabIconStamps()) { feeds, tabs ->
            buildMap {
                feeds.forEach { put(IconOwner.Feed(it.feedId), it.fetchedAt) }
                tabs.forEach { put(IconOwner.Tab(it.tabId), it.fetchedAt) }
            }
        }

    private val decoded = object : LruCache<IconOwner, Decoded>(MAX_DECODED_BYTES) {
        override fun sizeOf(key: IconOwner, value: Decoded): Int = value.bytes
    }

    private val asked = HashSet<IconOwner>()

    private var askedIn = -1

    fun cached(owner: IconOwner, stamp: Long?): ImageBitmap? =
        decoded[owner]?.takeIf { it.stamp == stamp }?.bitmap

    suspend fun bitmap(owner: IconOwner, stamp: Long?): ImageBitmap? =
        cached(owner, stamp) ?: withContext(Dispatchers.IO) {
            val png = when (owner) {
                is IconOwner.Feed -> dao.feedIconPng(owner.id)
                is IconOwner.Tab -> dao.tabIconPng(owner.id)
            }
            val bitmap = png?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            val image = bitmap?.asImageBitmap()
            decoded.put(owner, Decoded(stamp, image, bitmap?.byteCount?.coerceAtLeast(1) ?: 1))
            image
        }

    fun request(owner: IconOwner) {
        val start = session.starts.value
        val ask = synchronized(asked) {
            if (start != askedIn) {
                asked.clear()
                askedIn = start
            }
            asked.add(owner)
        }
        if (ask && !session.requestIcon(owner)) synchronized(asked) { asked.remove(owner) }
    }

    // A tab moved to another website: its new icon is read at once, whatever was asked this start.
    fun renew(owner: IconOwner) {
        synchronized(asked) { asked.add(owner) }
        decoded.remove(owner)
        if (!session.renewIcon(owner)) synchronized(asked) { asked.remove(owner) }
    }

    private class Decoded(val stamp: Long?, val bitmap: ImageBitmap?, val bytes: Int)

    private companion object {
        // In bytes, as an icon's size follows the density: some forty-five icons of 48 dp on the densest
        // screens, eighty at 420 dpi, so the Sources page and a screen of cards and chips all stay in;
        // a miss only decodes the stored PNG again.
        const val MAX_DECODED_BYTES = 5 * 1024 * 1024
    }
}

@Stable
class IconStamps(val icons: SiteIcons?, val stamps: Map<IconOwner, Long?>)

internal val LocalSiteIcons = compositionLocalOf { IconStamps(null, emptyMap()) }

@Composable
internal fun SiteIcon(feedId: Long?, monogram: String, size: Dp, modifier: Modifier = Modifier) =
    SiteIcon(owner = feedId?.let(IconOwner::Feed), monogram = monogram, size = size, modifier = modifier)

// Without `request` only a stored icon is drawn and none is asked for.
@Composable
internal fun SiteIcon(
    owner: IconOwner?,
    monogram: String,
    size: Dp,
    modifier: Modifier = Modifier,
    request: Boolean = true,
) {
    val local = LocalSiteIcons.current
    val icons = local.icons
    val hasPicture = owner != null && owner in local.stamps
    val stamp = owner?.let(local.stamps::get)
    val initial = if (hasPicture) icons?.cached(owner, stamp) else null
    // One coroutine per icon: a scroll composes many. Asking again is a no-op within a start.
    val bitmap by produceState(initialValue = initial, owner, stamp, hasPicture) {
        if (request && owner != null) icons?.request(owner)
        value = if (hasPicture) icons?.bitmap(owner, stamp) else null
    }
    val shape = RoundedCornerShape(Tokens.Reader.SITE_ICON_CORNER_PERCENT)
    // Favicons keep their own colours, so a hairline keeps a dark one apart from a dark ground and a
    // white one from a white card.
    val outlined = modifier.border(Tokens.Settings.swatchBorder, MaterialTheme.colorScheme.outlineVariant, shape)
    val shown = bitmap
    if (shown != null) {
        Image(bitmap = shown, contentDescription = null, modifier = outlined.size(size).clip(shape))
    } else {
        Monogram(monogram, size, shape, outlined)
    }
}

@Composable
private fun Monogram(letter: String, size: Dp, shape: RoundedCornerShape, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val fontSize = with(LocalDensity.current) { (size * Tokens.Reader.MONOGRAM_SCALE).toSp() }
    // A stand-in for a picture: a screen reader would read the letter out within the card or the tab.
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(scheme.secondaryContainer)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = letter,
            color = scheme.onSecondaryContainer,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = fontSize, lineHeight = fontSize),
        )
    }
}
