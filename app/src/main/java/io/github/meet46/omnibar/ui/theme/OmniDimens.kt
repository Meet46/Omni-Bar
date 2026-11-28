package io.github.meet46.omnibar.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/** 4.dp grid. Only these steps are used for spacing. */
object OmniSpacing {
    val s4 = 4.dp
    val s8 = 8.dp
    val s12 = 12.dp
    val s16 = 16.dp
    val s20 = 20.dp
    val s24 = 24.dp
    val s32 = 32.dp
}

object OmniShapes {
    val barCard = RoundedCornerShape(24.dp)
    /** Glass bar card. */
    val barCardGlass = RoundedCornerShape(32.dp)
    val chip = RoundedCornerShape(18.dp)
    val card = RoundedCornerShape(20.dp)
    val pill = CircleShape
    val iconTile = RoundedCornerShape(8.dp)
    /** "Grab text" block cards. */
    val block = RoundedCornerShape(16.dp)
    /** Dashboard text fields and the command block. */
    val field = RoundedCornerShape(16.dp)
    /** Omni Expressive grouped list: big outer corners. */
    val group = RoundedCornerShape(28.dp)
    /** Dashboard hero card. */
    val hero = RoundedCornerShape(32.dp)
}

object OmniGrab {
    /** Collapsed block cards show at most this many lines before "Show more". */
    const val COLLAPSED_LINES = 6
    /** The block list never grows past this fraction of the screen height. */
    const val LIST_MAX_SCREEN_FRACTION = 0.6f
}

/** "Pick text" (Live Text style): soft highlights behind the real screen's text. */
object OmniPick {
    /**
     * Pick text is always the fixed blue (not the wallpaper accent, which can be grey):
     * highlights, the picked fill and glow, and the badge.
     */
    val blue = OmniColors.accent
    /** White check on the blue badge (3.6:1, above the 3:1 needed for an icon). */
    val badgeCheck = OmniColors.textPrimary
    /** The rest of the screen is dimmed this much (black); highlights are cut out of it. */
    const val SCRIM_ALPHA = 0.25f
    /** Highlight around its text (less where a neighbour is close). */
    val highlightPadding = 6.dp
    val highlightCorner = 10.dp
    /** Neighbouring highlights never come closer than this (they shrink instead). */
    val highlightGap = 2.dp
    /** Resting highlight on sentences: white 18% (Obsidian) / accent 14% (Glass). */
    const val FILL_OBSIDIAN_ALPHA = 0.18f
    const val FILL_GLASS_ALPHA = 0.14f
    /** Picked: accent 30% with a soft accent glow around it. */
    const val FILL_SELECTED_ALPHA = 0.30f
    const val GLOW_ALPHA = 0.35f
    val glowRadius = 12.dp
    /** A tap this close to a highlight still picks it (small items: a count, "· 1h"). */
    val tapSlop = 12.dp
    /** Check badge on a picked highlight's top-right corner. */
    val badge = 16.dp
    val badgeIcon = 10.dp
    /** The part editor (long-press) never grows past this fraction of the screen height. */
    const val EDITOR_MAX_SCREEN_FRACTION = 0.4f
    val editorMaxWidth = 560.dp
}

/** "Spotlight" backdrop behind the overlay window. */
object OmniBackdrop {
    const val BLUR_RADIUS_PX = 40
    /** Used instead when opening with full blur dropped frames on this device. */
    const val BLUR_RADIUS_REDUCED_PX = 24
    /** Frames slower than this multiple of the display's frame time count as dropped. */
    const val JANK_FRAME_FACTOR = 1.5f
    /** Dropped frames during one open that trigger the reduced blur radius. */
    const val JANK_FRAMES_TO_REDUCE = 2
    const val DIM_WITH_BLUR = 0.25f
    const val DIM_WITHOUT_BLUR = 0.45f
}

object OmniSizes {
    val hairline = 1.dp
    val touchTarget = 48.dp
    /** Bar toolbar row height (min; grows with large fonts). */
    val toolbarHeight = 44.dp
    /** The bar's text selection menu (Cut / Copy / Paste / Select all). */
    val textMenuElevation = 8.dp
    /** Gap between the selection and the text menu (and the window edges). */
    val textMenuGap = 8.dp
    /** The Paste pill inside the empty input field. */
    val pastePillHeight = 32.dp
    val barMaxWidth = 560.dp
    val barShadowBlur = 24.dp
    /** Window y of the bar card's top edge. */
    val barTopOffset = 72.dp
    val chipHeight = 36.dp
    /** Omni Expressive icon tile: a morphing shape. */
    val iconTile = 36.dp
    val iconInTile = 18.dp
    val icon = 20.dp
    val iconSmall = 18.dp
    val iconTiny = 14.dp
    val progress = 14.dp
    val progressStroke = 2.dp
    /** Text column start in a grouped row: 16 padding + 36 tile + 8 gap. */
    val rowDividerInset = 60.dp
    /** Grouped list: gap between segments and the segments' inner corners. */
    val segmentGap = 3.dp
    val segmentInnerCorner = 8.dp
    /** Omni Expressive buttons: primary 56.dp, tonal 52.dp; corners squeeze to this when pressed. */
    val buttonHeight = 56.dp
    val buttonTonalHeight = 52.dp
    val buttonPressedCorner = 14.dp
    /** Dashboard header mark and the bridge test loader. */
    val headerMark = 60.dp
    val loaderDashboard = 22.dp
    val chipFadeEdge = 16.dp
    /** Shimmer placeholder chips shown while the first scan runs. */
    val shimmerChipWidths = listOf(112.dp, 88.dp)

    // Edge pill.
    val edgePillWidth = 5.dp
    val edgePillWidthActive = 7.dp
    val edgePillHeight = 64.dp
    val edgePillHeightActive = 72.dp
    val edgePillTouchWidth = 24.dp
    val edgePillBorder = 1.dp
    val edgePillShadow = 4.dp
    /** Window height: room for the grown pill plus a little slack for the touch area. */
    val edgePillWindowHeight = 80.dp
}
