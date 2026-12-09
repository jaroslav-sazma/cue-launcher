package app.cue.launcher.tv

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.cue.launcher.designsystem.ContrastEngine
import app.cue.launcher.designsystem.ShadowSpec
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.TypeSpec

// The TV platform layer over the shared core in :designsystem. Every value mirrors the design's
// tokens.json, which TvTokensContractTest holds it to, except the accent family,
// which AccentRoles derives, and the owner's overrides that test lists; what the core already has —
// blur radii, glass edges, inks, springs — is referenced from there, never restated.
object TvTokens {

    object Canvas {
        val width = 960.dp
        val height = 540.dp
    }

    object Layout {
        object Safe {
            val horizontal = 48.dp
            val vertical = 27.dp
        }

        object Header {
            val top = 27.dp
            val height = 42.dp
        }

        object HeroCompact {
            val top = 98.dp
            val height = 150.dp
        }

        object HeroNews {
            val top = 118.dp
            val rowTop = 334.dp
        }

        val rowsTopCompact = 250.dp
        val dockTop = 423.dp

        // Not in tokens.json: with the hero empty, Home's rows rise to where it starts.
        val rowsTopCollapsed = HeroCompact.top
    }

    object Colors {
        val bg = Color(0xFF161818)
        val textPrimary = opaque(ContrastEngine.INK_PRIMARY_LIGHT)
        val textOnBackdrop = Color(0xFFE6E1DA)
        val textSecondary = opaque(ContrastEngine.INK_SECONDARY_LIGHT)
        val textTertiary = Color(0xFFA7A19B)
        val focusFill = textPrimary
        val focusOnFill = opaque(ContrastEngine.INK_PRIMARY_DARK)
        val focusRing = textPrimary
        val metaDot = Color(0xFF8B8580)
        val scrimPanel = Color.Black.copy(alpha = 0.30f)
    }

    // The accent is the user's, so its family in tokens.json is a formula here: AccentRoles derives
    // it, and TvTokensContractTest feeds the design's accent through that to check the JSON values.
    object Accent {
        const val DEFAULT = ContrastEngine.INK_PRIMARY_LIGHT
        const val DESIGN = 0x8FD3C4
        const val CONTAINER_ALPHA = 0.22f
        const val CONTAINER_OUTLINE_ALPHA = 0.60f

        // The picker's choices, not in tokens.json: the default warm white and the design's teal,
        // then light tones of the same weight, which read on the dark ground as those two do.
        val PALETTE = listOf(DEFAULT, DESIGN, 0xA8C7FA, 0xCDBDFF, 0xF4B5D0, 0xFFB4A2, 0xF6C177, 0xB6D98B)
    }

    object Material {
        private const val THICK_TONE_RGB = 0xFF2C3030


        object Thin {
            val tone = Color(Tokens.Material.TONE_DARK).copy(alpha = 0.30f)
            val blur = Tokens.Material.thin.blurRadius
            val edge = Color(Tokens.Material.EDGE_COLOR).copy(alpha = Tokens.Material.thin.edgeDark)
            val edgeWidth = Tokens.Material.edgeWidth
            val shadow = ShadowSpec(offsetY = 4.dp, blurRadius = 18.dp, alpha = 0.28f)
        }

        object Regular {
            val tone = Color(Tokens.Material.TONE_DARK).copy(alpha = 0.42f)

            // Blur does nothing over the flat ground, so a panel there needs the denser tone.
            val toneOnFlatBg = Color(0xFF282C2C).copy(alpha = 0.72f)
            val blur = Tokens.Material.regular.blurRadius
            val edge = Color(Tokens.Material.EDGE_COLOR).copy(alpha = Tokens.Material.regular.edgeDark)
            val edgeWidth = Tokens.Material.edgeWidth
            val shadow = ShadowSpec(offsetY = 12.dp, blurRadius = 32.dp, alpha = 0.45f)
        }

        object Thick {
            val tone = Color(THICK_TONE_RGB).copy(alpha = 0.52f)
            val blur = Tokens.Material.thick.blurRadius
            val edge = Color(Tokens.Material.EDGE_COLOR).copy(alpha = Tokens.Material.thick.edgeDark)
            val edgeWidth = Tokens.Material.edgeWidth
        }

        const val SATURATE = 1.7f

        // Not in tokens.json: the phone's milky glass has no grain, so neither has the TV's.
        const val NOISE = 0f

        val liveBlurOnlyOn = listOf(LiveBlurSurface.Header, LiveBlurSurface.DockTray, LiveBlurSurface.SidePanels)

        object ReducedTransparency {
            val regular = Color(0xFF232727)
            val thick = Color(THICK_TONE_RGB)
            val edge = Color(Tokens.Material.EDGE_COLOR).copy(alpha = Tokens.Material.Opaque.EDGE_OPACITY)
            val blur = 0.dp
        }
    }

    enum class LiveBlurSurface { Header, DockTray, SidePanels }

    object Backdrop {
        val dimAll = Color.Black.copy(alpha = 0.35f)
        val scrimLeft = listOf(ScrimStop(0.96f, 0.0f), ScrimStop(0.79f, 0.34f), ScrimStop(0.0f, 0.67f))
        val scrimBottom = listOf(ScrimStop(0.0f, 0.35f), ScrimStop(0.91f, 0.61f), ScrimStop(1.0f, 0.75f))
        val homeHeight = 390.dp

        // tokens.json names the dwell here and in behavior, but it is one dwell (01-UX-CHOVANI.md
        // §5.4): the code reads Behavior.DWELL_MS, and this one only mirrors the design.
        const val DWELL_MS = Behavior.DWELL_MS
        const val FADE_MS = 300
    }

    // A stop of a scrim gradient, always drawn in Colors.bg.
    data class ScrimStop(val alpha: Float, val position: Float)

    data class TypeRole(
        val spec: TypeSpec,
        val maxWidth: Dp = Dp.Unspecified,
        val maxLines: Int = Int.MAX_VALUE,
        val uppercase: Boolean = false,
    )

    // Every role spells out its tracking: the theme's inherited body style carries its own, and the
    // TV scale has none where tokens.json names none.
    object Type {
        val displayNews = TypeRole(
            TypeSpec(48.sp, FontWeight.Medium, letterSpacing = (-0.5).sp, lineHeight = 1.0.em),
            maxWidth = 480.dp,
        )
        val displayHero = TypeRole(TypeSpec(38.sp, FontWeight.Medium, letterSpacing = 0.sp, lineHeight = 1.05.em))
        val clock = TypeRole(TypeSpec(22.sp, FontWeight.Medium, letterSpacing = 0.sp))
        val titleRow = TypeRole(TypeSpec(14.sp, FontWeight.Medium, letterSpacing = 0.sp))
        val titlePanel = TypeRole(TypeSpec(17.sp, FontWeight.Medium, letterSpacing = 0.sp))
        val bodyDesc = TypeRole(
            TypeSpec(15.sp, FontWeight.Normal, letterSpacing = 0.sp, lineHeight = 1.45.em),
            maxWidth = 480.dp,
            maxLines = 3,
        )
        val metaHero = TypeRole(TypeSpec(15.sp, FontWeight.Normal, letterSpacing = 0.sp))
        val metaNews = TypeRole(TypeSpec(13.sp, FontWeight.Normal, letterSpacing = 0.sp))
        val tab = TypeRole(TypeSpec(13.sp, FontWeight.Medium, letterSpacing = 0.sp))
        val eyebrow = TypeRole(TypeSpec(12.sp, FontWeight.Medium, letterSpacing = 0.7.sp), uppercase = true)
        val label = TypeRole(TypeSpec(12.sp, FontWeight.Normal, letterSpacing = 0.sp))
        val minimum = 12.sp

        // Not in tokens.json: the cap height of Google Sans Flex and of Roboto, its fallback, as a
        // share of the size; a pill centres its text on it (see PillText).
        const val CAP_HEIGHT = 0.71f
    }

    object Size {
        object CardContinue {
            val w = 208.dp
            val h = 117.dp
            val gap = 16.dp
            val radius = 12.dp
        }

        object Poster {
            val w = 100.dp
            val h = 150.dp
            val gap = 14.dp
            val radius = 10.dp
        }

        // The owner overrode the design's 60 dp on 2026-12-06: the card carries only its glyph and
        // the active filter's count. TvTokensContractTest knows the override.
        object FilterCard {
            val w = 30.dp
        }

        object DockIcon {
            val size = 60.dp
            val gap = 14.dp
            val radius = 20.dp
        }

        object DockTray {
            val paddingV = 9.dp
            val paddingH = 14.dp
            val radius = 26.dp
        }

        object HeaderButton {
            val h = 36.dp
            val tabPaddingH = 15.dp
            val radius = 18.dp
        }

        object HeaderGroup {
            val padding = 3.dp
            val radius = 21.dp
        }

        val avatar = 36.dp

        object SidePanel {
            val w = 230.dp
            val inset = 24.dp
            val radius = 22.dp
            val itemH = 32.dp
            val itemRadius = 16.dp
        }

        object ServiceBadge {
            val h = 21.dp
            val paddingH = 8.dp
            val inset = 8.dp
        }

        object Progress {
            val h = 3.dp
            val inset = 10.dp
            val bottom = 9.dp
            val radius = 1.5.dp
        }

        object KeyHint {
            val h = 20.dp
            val minW = 28.dp
        }

        object AppsSearchField {
            val h = 30.dp
            val radius = 15.dp
        }

        object AppsGrid {
            const val COLUMNS = 6

            object Tile {
                val w = 132.dp
                val h = 74.dp
                val gap = 14.dp
                val radius = 12.dp
            }
        }
    }

    object Focus {
        object Card {
            const val SCALE = 1.10f
            val ring = 2.dp
            val shadow = ShadowSpec(offsetY = 12.dp, blurRadius = 28.dp, alpha = 0.55f)
        }

        object Control {
            const val SCALE = 1.06f
            val fill = Colors.focusFill
            val content = Colors.focusOnFill
        }

        object AnchorGhost {
            val dash = 1.5.dp
            val color = Colors.focusRing.copy(alpha = 0.6f)
        }

        const val DIMMED_ROW_OPACITY = 0.5f
        const val DISABLED_OPACITY = 0.45f
    }

    // 02-DESIGN-TOKENY.md §7 names the anchor's stroke; its dash and its distance off the tile are
    // not drawn in the design. The dock's move ring is the same stroke.
    object Ghost {
        val outset = 3.dp
        val dashOn = 4.dp
        val dashOff = 3.dp
    }

    object Behavior {
        const val LONG_PRESS_MS = 500L
        const val DOUBLE_HOME_MS = 450L
        const val DWELL_MS = 450L
        const val TOAST_MS = 2600L
        const val SHORT_CONTINUE_MIN = 30
        const val NEWS_WINDOW_DAYS = 31
        const val POSTER_CACHE_MB = 100

        // Not in tokens.json: 02-DESIGN-TOKENY.md §8's 8 Hz, above which a row no longer glides.
        const val RAPID_STEP_MS = 125L

        // Not in tokens.json: how stale a held key's repeat may be when it is processed. On a TV
        // whose step costs more than the 50 ms repeat interval the queue would otherwise grow
        // without bound and focus would freeze, then leap; dropping the late repeats paces the held
        // arrow to what the device actually renders. A fast device never falls this far behind.
        const val STALE_STEP_MS = 80L
    }

    // Names of the shared springs, resolved against the core's motion scheme by Spring.spec().
    enum class Spring { EffectsFast, EffectsDefault, SpatialDefault, SpatialFast }

    data class Transition(val spring: Spring, val crossfade: Boolean = false)

    object Motion {
        val focusScale = Transition(Spring.EffectsFast)
        val rowScroll = Transition(Spring.SpatialDefault)
        val heroToNewsDetail = Transition(Spring.SpatialDefault)
        val dwellReveal = Transition(Spring.EffectsDefault)
        val panel = Transition(Spring.SpatialDefault)
        val pageSwitch = Transition(Spring.EffectsDefault, crossfade = true)

        // Not in tokens.json, like Layout.rowsTopCollapsed; reduced motion snaps it.
        val heroCollapse = Transition(Spring.SpatialDefault)

        // Not in tokens.json: a header button spelling out its label on focus grows with the focus
        // scale, so it takes the fast spatial spring, a size being a spatial value.
        val focusExpand = Transition(Spring.SpatialFast)

        // The toast's 8 dp rise is the toast's own fast effect in 02-DESIGN-TOKENY.md §8.
        val toast = Transition(Spring.EffectsFast)

        // Not in tokens.json: a Home row's cards move aside for its filter card as focus enters the
        // row and back to the row's start as it leaves, the card fading in and out with the move; a
        // move, so reduced motion snaps it.
        val filterCardShift = Transition(Spring.SpatialDefault)
        const val REDUCED_MOTION_CROSSFADES = true
    }

    // Measured off design/TVHome.dc.html, which draws them; tokens.json does not name them.
    object Header {
        val itemGap = 8.dp
        val groupItemGap = 2.dp
        val glyph = 17.dp
        val labelGap = 6.dp
        val clockDateGap = 8.dp

        // Not drawn in the design: the bell's count. Unfocused its end sits on the glyph's upper corner,
        // riding over the button as a badge does on an app icon but inside the group's rounded end,
        // which is concentric with the button: a longer count grows over the glyph, not the outline.
        // Its one or two digits go below the type scale's minimum there, as an icon badge's do.
        // Focused it joins the label inside the pill, at the minimum, to stand level with the label.
        val badgeCorner = Badge(
            h = 12.dp,
            paddingH = 3.dp,
            type = TypeRole(TypeSpec(9.sp, FontWeight.Bold, letterSpacing = 0.sp, lineHeight = 1.0.em)),
        )
        val badgeInline = Badge(
            h = 16.dp,
            paddingH = 4.dp,
            type = TypeRole(TypeSpec(Type.minimum, FontWeight.Bold, letterSpacing = 0.sp, lineHeight = 1.0.em)),
        )
        val badgeEnd = 6.dp
        val badgeTop = 3.dp

        data class Badge(val h: Dp, val paddingH: Dp, val type: TypeRole)
    }

    // Measured off design/TVHome.dc.html like Header; 02-DESIGN-TOKENY.md §7 names the card's edge.
    object Hero {
        val width = 550.dp
        val gap = 7.dp
        val hintTop = 7.dp
        val hintGap = 14.dp
        val hintKeyGap = 5.dp
        val hintKeyPaddingH = 6.dp
        val hintKey = TypeRole(TypeSpec(12.sp, FontWeight.Bold, letterSpacing = 0.sp))
    }

    object ContinueRow {
        val titleHeight = 22.dp
        val cardsTop = 17.dp
    }

    object ContinueCard {
        val edge = Color.White.copy(alpha = 0.12f)
        val edgeWidth = 1.dp
        val badge = TypeRole(TypeSpec(12.sp, FontWeight.Medium, letterSpacing = 0.sp))
        val keyArt = TypeRole(TypeSpec(15.sp, FontWeight.Bold, letterSpacing = 0.5.sp), maxLines = 2, uppercase = true)
        val keyArtInk = Color.White.copy(alpha = 0.92f)
        val keyArtStart = 11.dp
        val keyArtBottom = 20.dp
        val progressTrack = Color.White.copy(alpha = 0.28f)

        // The artwork fades in like the backdrop (02-DESIGN-TOKENY.md §4).
        const val IMAGE_FADE_MS = Backdrop.FADE_MS

        // Without live blur on a scrolling card (§3), the glass behind a badge or a missing image is
        // the reduced-transparency tone, which reads on any artwork.
        val badgeTone = Material.ReducedTransparency.thick
        val fallbackTone = Material.ReducedTransparency.thick

        // The access card is drawn like the row's filter card in the design.
        val noticeTone = Color.White.copy(alpha = 0.06f)
        val noticeEdge = Color.White.copy(alpha = 0.16f)
        val noticeGlyph = 22.dp
        val noticeGap = 6.dp
        val noticePadding = 12.dp
    }

    // Measured off design/TVHome.dc.html, which draws the tray a little left of the safe column and
    // a letter on glass where an icon is still missing. The move ring is the anchor ghost's stroke
    // (02-DESIGN-TOKENY.md §7), set off the focus-scaled icon; its dash and the arrows are not drawn
    // in the design.
    object Dock {
        val trayStart = 40.dp
        val fallbackLetter = TypeRole(TypeSpec(23.sp, FontWeight.Medium, letterSpacing = 0.sp))
        val allAppsGlyph = 26.dp
        val moveRingOutset = 5.dp
        val moveDash = Ghost.dashOn
        val moveGap = Ghost.dashOff
        val moveArrow = 24.dp
    }

    // The tile's icon fallback (tokens.json: "fallback ikona na glass.thick") carries the label too,
    // since unlike a banner an icon rarely spells the app's name; the icon is the dock's squircle.
    object Apps {
        val fallbackIcon = 32.dp
        val fallbackIconRadius = fallbackIcon * (Size.DockIcon.radius / Size.DockIcon.size)
        val tileLabel = TypeRole(TypeSpec(12.sp, FontWeight.Medium, letterSpacing = 0.sp), maxLines = 1)

        // Room above and below the tiles for the focus scale and ring, inside the clipped grid.
        val focusRoom = 8.dp

        // tokens.json's pill at the size of the owner's Google TV reference, ≈44 dp tall at this
        // canvas, here the header bar's 42 dp, on the flat-ground glass with no outline; the round
        // ends need the reference's wider inset before the glyph.
        val searchHeight = Layout.Header.height
        val searchShape = CircleShape
        val searchPaddingH = 24.dp
        val searchGlyph = 20.dp
        val searchGap = 10.dp
        val searchText = Type.metaHero

        // The platform's wrap for a legacy icon that does not fill its square, as the phone launcher
        // draws it (AppIconLoader): a white plate with the icon scaled in.
        val legacyPlate = Color.White
        const val LEGACY_ICON_SCALE = 0.7f
    }

    // Measured off design/TVFiltr.dc.html, whose filter panel the options panel mirrors on the right.
    object Panel {
        val top = 80.dp
        val paddingV = 14.dp
        val paddingH = 9.dp
        val itemGap = 2.dp

        // 02-DESIGN-TOKENY.md §6 names it; tokens.json does not.
        val itemPaddingH = 11.dp
        val headerPaddingTop = 2.dp
        val headerPaddingBottom = 5.dp
        val headerGap = 3.dp
        val item = TypeRole(TypeSpec(13.sp, FontWeight.Normal, letterSpacing = 0.sp), maxLines = 1)
        val itemSelected = TypeRole(TypeSpec(13.sp, FontWeight.Medium, letterSpacing = 0.sp), maxLines = 1)
        const val ITEM_SELECTED_SCALE = 1.04f
        val itemShadow = ShadowSpec(offsetY = 6.dp, blurRadius = 16.dp, alpha = 0.4f)

        // 02-DESIGN-TOKENY.md §8: the panel slides in by this much as it fades.
        val slide = 24.dp

        // Not in the design: the hairline between a panel's groups, the glass edge's own stroke.
        val divider = Material.Regular.edgeWidth
        val dividerGap = 6.dp

        // Not in the design: how far a scrolling list reaches into the gap above it, so the selected
        // row's scale, shadow and corners are not cut at the list's top (see panelListRoom). It stays
        // within the header's bottom padding and the item gap.
        val listRoom = 6.dp

        // Not in the design: the depth over which a list fades out at an end it can scroll past, the
        // mask's alpha going from none at the edge to all of it.
        val listFade = 16.dp
        val listFadeMask = listOf(Color.Transparent, Color.Black)

        // Not in the design: the selected row grows by ITEM_SELECTED_SCALE but by no more than this on
        // either side, which keeps a wide panel's row inside paddingH.
        val itemGrowthMax = 5.dp
    }

    // Not in the design: the pairing code of Manage from phone sits on a white plate inside the
    // settings panel, dark modules on light as every camera reads a QR code, the plate's padding its
    // quiet zone.
    object Manage {
        val code = 144.dp
        val plateRadius = 12.dp
        val platePadding = 10.dp
        val plate = Color(0xFFFFFFFF)
        val ink = Color(0xFF000000)
        val sectionGap = 6.dp
    }

    // The notification panel is the settings panel with a list: each row the app's icon, the dock's
    // squircle at the size of two lines, beside the title and the text. The adb line without access is
    // set in a monospace face on the key field's glass.
    object Notifications {
        val icon = 24.dp
        val iconRadius = icon * (Size.DockIcon.radius / Size.DockIcon.size)
        val iconGap = 10.dp
        val glyph = 18.dp
        val code = TypeRole(TypeSpec(12.sp, FontWeight.Normal, letterSpacing = 0.sp, lineHeight = 1.35.em))
        val codeFont = FontFamily.Monospace
        val codePadding = 8.dp
        val codeRadius = 8.dp
    }

    // Measured off design/TVFiltr.dc.html: the card is Size.FilterCard.w wide and as tall as its row's
    // cards, tinted with the accent container while its filter is active (02-DESIGN-TOKENY.md §6, §7).
    object FilterCard {
        val paddingV = 8.dp
        val gap = 5.dp
        val glyph = 20.dp
        val tone = ContinueCard.noticeTone
        val edge = ContinueCard.edge
    }

    // The filter panel of design/TVFiltr.dc.html, the options panel's mirror on the left. While it is
    // open Home's hero and rows stand right of it, from contentStart, and the header dims.
    object FilterPanel {
        val groupPaddingTop = 9.dp
        val groupPaddingBottom = 3.dp
        val countOnFill = Color(0xFF434947)
        val glyph = 14.dp
        val glyphGap = 7.dp
        val markGap = 6.dp
        val contentStart = 280.dp
        const val HEADER_OPACITY = 0.5f
    }

    // The settings panel is the options panel with richer rows; the design draws none of them. A row
    // with a second line grows by its padding, the swatches are the dock's squircle made round, and
    // the key field is a row on the header's glass.
    object Settings {
        val rowPaddingV = 6.dp
        val rowGap = 8.dp
        // The label size with a line height of its own; the inherited body line height is twice it.
        val supporting = TypeRole(TypeSpec(12.sp, FontWeight.Normal, letterSpacing = 0.sp, lineHeight = 1.35.em))
        val description = supporting.copy(maxLines = 4)
        val swatch = 18.dp
        val swatchGap = 6.dp
        val swatchRingGap = 2.dp
        val swatchCheck = 13.dp

        // Not in the design: a row whose label outgrows the panel, as the background switches' do,
        // wraps to this many lines, and so does its status. The wrapped label keeps the supporting
        // line's 1.35 em, which on its own 13 sp is a little more than under it.
        const val WRAPPED_LINES = 2
        val wrappedLineHeight = supporting.spec.lineHeight

        // Not in the design: what the background switches ask of the user is said in full.
        val detail = supporting.copy(maxLines = 12)
    }

    // Not in the design: a license opened from the settings widens their panel to a column of body
    // type at the body's measure, paragraphs a row gap apart; ↑↓ scroll it by a share of the view.
    object Licenses {
        val text = Type.bodyDesc.spec
        val readingW = Type.bodyDesc.maxWidth + (Panel.paddingH + Panel.itemPaddingH) * 2
        val paragraphGap = Settings.rowGap

        // Not in the design: what keeps the focus ring of a scrolling text off its first and last line.
        val ringInset = 6.dp
        const val SCROLL_SHARE = 0.6f
    }

    // Measured off design/TVNovinka.dc.html, which draws the News row under the detail.
    object NewsRow {
        val titleHeight = 20.dp
        val cardsTop = 17.dp
        val height = titleHeight + cardsTop + Size.Poster.h

        // Not in tokens.json: on Home the row waits below the dock's tray, a poster gap under it, and
        // rises to Layout.HeroNews.rowTop when focus enters it.
        val topCompact = Layout.dockTop + Size.DockIcon.size + Size.DockTray.paddingV * 2 + Size.Poster.gap
    }

    // Not in the design: Home's last row is the Apps grid's tiles in a row, each with the input's glyph
    // where a tile puts an app's icon. It waits below News, a poster gap under it, or in News's place
    // without it, and rises to where Continue stands, under the hero, when focus enters it.
    object InputsRow {
        val titleHeight = NewsRow.titleHeight
        val cardsTop = NewsRow.cardsTop
        val tileW = Size.AppsGrid.Tile.w
        val tileH = Size.AppsGrid.Tile.h
        val gap = Size.AppsGrid.Tile.gap
        val radius = Size.AppsGrid.Tile.radius
        val inset = Size.ServiceBadge.inset
        val glyph = Apps.fallbackIcon
        val label = Apps.tileLabel
        val topAlone = NewsRow.topCompact
        val topAfterNews = NewsRow.topCompact + NewsRow.height + Size.Poster.gap
        val focusedTop = Layout.rowsTopCompact
    }

    // A poster without its image: the design's key-art title (02-DESIGN-TOKENY.md §5, `keyart`).
    object PosterCard {
        val keyArt = TypeRole(
            TypeSpec(12.sp, FontWeight.Bold, letterSpacing = 0.3.sp, lineHeight = 1.1.em),
            maxLines = 4,
            uppercase = true,
        )
        val keyArtStart = 8.dp
        val keyArtBottom = 9.dp
    }

    // Measured off design/TVNovinka.dc.html; the skeleton lines and the star's size are not drawn
    // there beyond the star glyph at the meta's size.
    object NewsDetail {
        val width = 500.dp
        val gap = 9.dp
        val descTop = 2.dp
        val hintTop = 5.dp
        val star = 14.dp
        val starGap = 3.dp
        val skeletonBar = 10.dp
        val skeletonGap = 12.dp
        val skeletonTone = Color.White.copy(alpha = 0.10f)
        val skeletonWidths = listOf(0.92f, 0.6f)

        // The kicker and the meta line set their own line height: the inherited body one is about
        // twice their size and would push the detail into the row under it.
        val lineHeight = 1.25.em

        // Above the News row the rows it rose over are gone within this part of the rise, as the
        // hero is within the hero collapse's.
        const val FADE_SPAN = 0.3f
    }

    // The Discover page's way to the key is the Apps search pill, sized to its label, set where Home's
    // cards begin less the row title, so it keeps clear of the hero's hint line. Its rows stand a
    // poster gap apart.
    object Discover {
        val top = Layout.rowsTopCompact + ContinueRow.cardsTop
        val glyph = Apps.searchGlyph
        val gap = Apps.searchGap
        val paddingH = Apps.searchPaddingH
        val height = Apps.searchHeight
        val rowGap = Size.Poster.gap
    }

    // 01-UX-CHOVANI.md §15 names the place and the duration, 02 §8 the motion; the pill borrows the
    // header button's height and padding.
    object Toast {
        val bottom = Layout.Safe.vertical
        val height = Size.HeaderButton.h
        val paddingH = Size.HeaderButton.tabPaddingH
        val slide = 8.dp
    }
}

private const val OPAQUE_ALPHA = 0xFF000000

private fun opaque(rgb: Int): Color = Color(OPAQUE_ALPHA or rgb.toLong())
