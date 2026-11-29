package io.github.meet46.omnibar

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import io.github.meet46.omnibar.ui.theme.BarPalette

import io.github.meet46.omnibar.ui.theme.inBar

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import io.github.meet46.omnibar.ui.theme.GlassTokens
import io.github.meet46.omnibar.ui.theme.OmniBackdrop
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.CompositingStrategy
import io.github.meet46.omnibar.ui.theme.GlassFixed
import androidx.compose.ui.unit.LayoutDirection
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import io.github.meet46.omnibar.ui.components.OmniChip
import android.widget.Toast
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ContentPaste
import android.content.ClipDescription
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.ScreenSearchDesktop
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CurrencyRupee
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.animation.core.Animatable
import io.github.meet46.omnibar.ui.components.MorphLoader
import io.github.meet46.omnibar.ui.components.PopIn
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.graphicsLayer
import io.github.meet46.omnibar.ui.components.reject
import kotlinx.coroutines.launch
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.animation.SizeTransform
import io.github.meet46.omnibar.ui.components.ChipRow
import io.github.meet46.omnibar.ui.components.ShimmerChips
import io.github.meet46.omnibar.ui.components.drawBackground
import io.github.meet46.omnibar.ui.components.drawBorder
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.meet46.omnibar.ui.components.ChipUi
import io.github.meet46.omnibar.ui.components.confirm
import io.github.meet46.omnibar.ui.components.pressable
import io.github.meet46.omnibar.ui.components.tick
import io.github.meet46.omnibar.ui.theme.LocalReducedMotion
import io.github.meet46.omnibar.ui.theme.OmniBarTheme
import io.github.meet46.omnibar.ui.theme.LocalBarPalette
import io.github.meet46.omnibar.ui.theme.ProvideBarPalette
import io.github.meet46.omnibar.ui.theme.rememberBarPalette
import io.github.meet46.omnibar.ui.theme.OmniColors
import io.github.meet46.omnibar.ui.theme.OmniMotion
import io.github.meet46.omnibar.ui.theme.OmniShapes
import io.github.meet46.omnibar.ui.theme.OmniSizes
import io.github.meet46.omnibar.ui.theme.OmniSpacing
import io.github.meet46.omnibar.ui.theme.OmniType
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------------------------
// UI models
// ---------------------------------------------------------------------------------------------

enum class PreviewTone { Result, Hint, Success, Warning, Danger, Loading }

@Immutable
data class PreviewUi(
    val text: String,
    val tone: PreviewTone,
    val icon: ImageVector,
    /** Shows the ↵ hint on the right (the pill does the same as Enter). */
    val showEnterHint: Boolean,
    /** Content type; the pill animates only when this changes, not on every keystroke. */
    val kind: PreviewKind = PreviewKind.Feedback,
    /** Small text button on the right (hard errors: "Retry"). */
    val actionLabel: String? = null,
)

private const val BEAMED = "Beamed to Windows 11"
private const val CLIPBOARD_EMPTY = "Clipboard is empty"
private const val NOTHING_TO_PICK = "No text to pick on this screen"
private const val RETRY = "Retry"

private const val LAPTOP_CLIPBOARD_EMPTY = "Laptop clipboard is empty"

/** Icon for a laptop command (preview pill, loading pill). */
private fun LaptopCommand.icon(): ImageVector = when (cmd) {
    LaptopCommand.LOCK -> Icons.Rounded.Lock
    LaptopCommand.OPEN -> Icons.Rounded.OpenInBrowser
    else -> Icons.Rounded.ScreenSearchDesktop
}

/** Loading pill while a laptop request is in flight; [target] is the host name or IP. */
private fun laptopLoadingPreview(request: LaptopRequest, target: String): PreviewUi = when (request) {
    is LaptopRequest.Beam -> PreviewUi("Beaming to $target…", PreviewTone.Loading, Icons.Rounded.Laptop, showEnterHint = false)
    LaptopRequest.Pull -> PreviewUi("Getting from $target…", PreviewTone.Loading, Icons.Rounded.Download, showEnterHint = false)
    is LaptopRequest.Run -> PreviewUi("Sending to $target…", PreviewTone.Loading, request.command.icon(), showEnterHint = false)
    is LaptopRequest.Ghost -> PreviewUi("Connecting to $target…", PreviewTone.Loading, Icons.Rounded.Keyboard, showEnterHint = false)
    LaptopRequest.LockOrUnlock -> PreviewUi("Checking $target…", PreviewTone.Loading, Icons.Rounded.Lock, showEnterHint = false)
    is LaptopRequest.BeamPicture -> PreviewUi("Beaming picture to $target…", PreviewTone.Loading, Icons.Rounded.Image, showEnterHint = false)
}

/** A finished laptop request. */
private sealed interface LaptopReply {
    data object Beamed : LaptopReply
    /** "" = the laptop's clipboard was empty ([picturesSupported] false: an old script, which can't send a picture). */
    data class Pulled(val text: String, val picturesSupported: Boolean = true) : LaptopReply
    /** Snap to Laptop: a picture from the laptop, saved in Pictures/Omni-Bar and copied. */
    data object PulledPicture : LaptopReply
    /** Snap to Laptop: the picture is on the laptop's clipboard. */
    data object SentPicture : LaptopReply
    data class Ran(val message: String) : LaptopReply
    /** The laptop opened its Ghost Keyboard window for [session]. */
    data class GhostStarted(val laptop: GhostLaptop, val session: Int) : LaptopReply
    /** Toolbar Lock / Unlock found the laptop already locked: pc unlock takes over. */
    data object IsLocked : LaptopReply
}

private val LaptopReply.isEmptyPull: Boolean get() = this is LaptopReply.Pulled && text.isEmpty()

/** Success text (the success morph); an empty pull reads as the warning text. */
private val LaptopReply.label: String
    get() = when (this) {
        LaptopReply.Beamed -> BEAMED
        is LaptopReply.Pulled -> when (text.length) {
            0 -> if (picturesSupported) LAPTOP_CLIPBOARD_EMPTY else SnapRules.NO_TEXT_OLD_SCRIPT
            1 -> "Got 1 character from laptop"
            else -> "Got ${text.length} characters from laptop"
        }
        LaptopReply.PulledPicture -> SnapRules.GOT
        LaptopReply.SentPicture -> SnapRules.SENT
        is LaptopReply.Ran -> message
        is LaptopReply.GhostStarted -> GhostKeyboard.STARTED
        LaptopReply.IsLocked -> PcUnlockRules.IS_LOCKED
    }

private val LaptopReply.icon: ImageVector
    get() = when (this) {
        LaptopReply.Beamed -> Icons.Rounded.Laptop
        is LaptopReply.Pulled -> Icons.Rounded.Download
        LaptopReply.PulledPicture, LaptopReply.SentPicture -> Icons.Rounded.Image
        is LaptopReply.Ran -> Icons.Rounded.Laptop
        is LaptopReply.GhostStarted -> Icons.Rounded.Keyboard
        LaptopReply.IsLocked -> Icons.Rounded.Lock
    }

/** Hard error (PC unreachable, wrong PIN): danger tint + Retry. */
private fun hardErrorPreview(message: String) =
    PreviewUi(message, PreviewTone.Danger, Icons.Rounded.ErrorOutline, showEnterHint = false, actionLabel = RETRY)

/** Preview content types (math → command → error …) for the content-swap animation. */
enum class PreviewKind { Math, Command, Text, Error, Feedback, Success }

private const val PLACEHOLDER = "Type math, 'wa 98…', 'pc'…"
private const val GRAB_PLACEHOLDER = "Filter text…"

/** Live preview for the parsed input (errors in warning). */
fun Command.toPreview(): PreviewUi? {
    val icon: ImageVector = when (this) {
        Command.Empty -> return null
        is Command.Math -> Icons.Rounded.Calculate
        is Command.MathError, is Command.Invalid -> Icons.Rounded.Warning
        is Command.WhatsApp -> Icons.AutoMirrored.Rounded.Chat
        is Command.Beam, Command.BeamClipboard -> Icons.Rounded.Laptop
        Command.PullFromPc -> Icons.Rounded.Download
        is Command.Laptop -> command.icon()
        is Command.OpenSettings -> when (panel) {
            SettingsPanel.Internet -> Icons.Rounded.Wifi
            SettingsPanel.Bluetooth -> Icons.Rounded.Bluetooth
            SettingsPanel.Hotspot -> Icons.Rounded.WifiTethering
            SettingsPanel.Battery -> Icons.Rounded.BatterySaver
        }
        is Command.Timer -> Icons.Rounded.Timer
        is Command.Search -> Icons.Rounded.TravelExplore
        is Command.OpenLink -> Icons.Rounded.Link
        Command.Ghost -> Icons.Rounded.Keyboard
        Command.PcUnlock -> Icons.Rounded.LockOpen
        Command.Snap -> Icons.Rounded.PhotoCamera
        is Command.Text -> Icons.Rounded.ContentCopy
    }
    return when (this) {
        // Follows the session (Compose state): Enter stops it while it runs.
        Command.Ghost -> PreviewUi(
            if (GhostKeyboardSession.isRunning) GhostKeyboard.STOP_LABEL else preview,
            PreviewTone.Result,
            icon,
            showEnterHint = true,
            kind = PreviewKind.Command,
        )
        is Command.Math -> PreviewUi(preview, PreviewTone.Result, icon, showEnterHint = true, kind = PreviewKind.Math)
        is Command.MathError, is Command.Invalid ->
            PreviewUi(preview, PreviewTone.Warning, icon, showEnterHint = false, kind = PreviewKind.Error)
        is Command.Text -> PreviewUi(preview, PreviewTone.Hint, icon, showEnterHint = true, kind = PreviewKind.Text)
        else -> PreviewUi(preview, PreviewTone.Result, icon, showEnterHint = true, kind = PreviewKind.Command)
    }
}

/** Typed link: the two chips right under the input ("Open link · Enter" is the phone one). */
object LinkChips {
    const val PHONE = "link:phone"
    const val LAPTOP = "link:laptop"
    val all = listOf(
        ChipUi(PHONE, "Open on Phone", Icons.Rounded.PhoneAndroid, OmniColors.accent, successLabel = CommandRouter.OPENING_LINK),
        ChipUi(LAPTOP, "Open on Laptop", Icons.Rounded.Laptop, OmniColors.accent),
    )
}

/** "snap": the two chips right under the input (Enter = Camera). */
object SnapChips {
    const val CAMERA = "snap:camera"
    const val PHOTOS = "snap:photos"
    const val OPENING_CAMERA = "Opening camera"
    const val OPENING_PHOTOS = "Opening photos"
    val all = listOf(
        ChipUi(CAMERA, "Camera", Icons.Rounded.PhotoCamera, OmniColors.accent, successLabel = OPENING_CAMERA),
        ChipUi(PHOTOS, "Photos", Icons.Rounded.PhotoLibrary, OmniColors.accent, successLabel = OPENING_PHOTOS),
    )
}

/** Success morph shown on the preview pill after Enter (then the bar closes). */
fun successPreview(label: String) =
    PreviewUi(label, PreviewTone.Success, Icons.Rounded.Check, showEnterHint = false, kind = PreviewKind.Success)

/** History chip: grey (textSecondary tint) with the History icon. */
fun historyChip(value: String) = ChipUi(
    key = OmniBarState.HISTORY_KEY_PREFIX + value,
    label = CommandRouter.ellipsize(value, HISTORY_LABEL_CHARS),
    icon = Icons.Rounded.History,
    tint = OmniColors.textSecondary,
    successLabel = "Copied again",
)

private const val HISTORY_LABEL_CHARS = 24

private fun foundBlocksPreview(count: Int) = PreviewUi(
    text = if (count == 1) "Found 1 text block" else "Found $count text blocks",
    tone = PreviewTone.Result,
    icon = Icons.Rounded.Refresh,
    showEnterHint = false,
)

private val ScanningPreview = PreviewUi("Re-scanning…", PreviewTone.Loading, Icons.Rounded.Refresh, showEnterHint = false)
/** The first scan is taking a while (a huge page): it always completes, never partial. */
private val ReadingPreview = PreviewUi("Reading screen…", PreviewTone.Loading, Icons.Rounded.Refresh, showEnterHint = false)
/** First scans quicker than this show only the shimmer chips. */
private const val READING_PILL_DELAY_MS = 600L
private val NothingFoundPreview = PreviewUi("Nothing found on screen", PreviewTone.Warning, Icons.Rounded.SearchOff, showEnterHint = false)

private fun foundPreview(count: Int) = PreviewUi(
    text = if (count == 1) "Found 1 item" else "Found $count items",
    tone = PreviewTone.Result,
    icon = Icons.Rounded.Refresh,
    showEnterHint = false,
)

private fun softErrorPreview(message: String) =
    PreviewUi(message, PreviewTone.Warning, Icons.Rounded.Warning, showEnterHint = false)

/** Maps a parsed chip to its look (its icon and colours). */
fun ScrapedChip.toUi(): ChipUi {
    val icon: ImageVector = when (action) {
        ChipAction.BEAM_TO_PC, ChipAction.BEAM_CLIPBOARD -> Icons.Rounded.Laptop
        ChipAction.OPEN_ON_LAPTOP -> if (id == HandoffDetector.CHIP_ID) Icons.Rounded.Laptop else Icons.Rounded.OpenInBrowser
        ChipAction.RESCAN -> Icons.Rounded.Refresh
        ChipAction.OPEN_WIFI -> Icons.Rounded.Wifi
        ChipAction.WHATSAPP -> Icons.AutoMirrored.Rounded.Chat
        ChipAction.GHOST_KEYBOARD -> Icons.Rounded.Keyboard
        ChipAction.COPY -> when (type) {
            ChipType.OTP -> Icons.Rounded.Key
            ChipType.UPI -> Icons.Rounded.CurrencyRupee
            ChipType.PHONE -> Icons.Rounded.Call
            ChipType.URL -> Icons.Rounded.Link
            ChipType.CODE -> Icons.Rounded.LocalShipping
            ChipType.SYSTEM -> Icons.Rounded.ContentCopy
        }
    }
    val tint = when {
        // An action, not a fallback: accent like the other action chips.
        action == ChipAction.GHOST_KEYBOARD -> OmniColors.accent
        type == ChipType.OTP || type == ChipType.CODE || type == ChipType.URL -> OmniColors.accent
        type == ChipType.UPI || type == ChipType.PHONE -> OmniColors.success
        else -> OmniColors.warning
    }
    return ChipUi(
        key = id,
        label = label,
        icon = icon,
        tint = tint,
        iconTint = if (action == ChipAction.WHATSAPP) OmniColors.whatsapp else tint,
        successLabel = when (action) {
            ChipAction.COPY -> "Copied"
            ChipAction.WHATSAPP -> "Opening WhatsApp"
            ChipAction.OPEN_WIFI -> "Opening Wi-Fi"
            ChipAction.GHOST_KEYBOARD -> GhostKeyboard.STOPPED
            else -> "Done"
        },
    )
}

/** Sample state for the dashboard's live mini render. */
object OmniBarSample {
    const val input = "1850 + 18%"
    val preview = PreviewUi("= 2,183.00", PreviewTone.Result, Icons.Rounded.Calculate, showEnterHint = true, kind = PreviewKind.Math)
    val chips = listOf(
        ChipUi("sample-otp", "Copy OTP · 4829", Icons.Rounded.Key, OmniColors.accent),
        ChipUi(
            "sample-wa",
            "WhatsApp · 98765…",
            Icons.AutoMirrored.Rounded.Chat,
            tint = OmniColors.success,
            iconTint = OmniColors.whatsapp,
        ),
    )
}

// ---------------------------------------------------------------------------------------------
// Overlay root
// ---------------------------------------------------------------------------------------------

/** Holds card / root positions without triggering recomposition. */
private class OutsideTapTracker {
    var rootOffset: Offset = Offset.Zero
    var cardBounds: Rect = Rect.Zero
}

/**
 * Open/close motion of the card. Values are read only inside graphicsLayer {}, so the
 * animation redraws the card without recomposing it.
 */
private class BarMotion {
    val alpha = Animatable(0f)
    val scale = Animatable(OmniMotion.OPEN_SCALE)
    val offsetY = Animatable(0f)

    /** [expressive] (Flex): starts smaller and higher and springs in with a little overshoot. */
    suspend fun open(reduced: Boolean, density: Density, expressive: Boolean = false) = coroutineScope {
        if (reduced) {
            scale.snapTo(1f)
            offsetY.snapTo(0f)
            alpha.animateTo(1f, OmniMotion.reducedFade())
            return@coroutineScope
        }
        if (alpha.value == 0f) {
            scale.snapTo(if (expressive) OmniMotion.OPEN_SCALE_EXPRESSIVE else OmniMotion.OPEN_SCALE)
            val offset = if (expressive) OmniMotion.OpenOffsetExpressive else OmniMotion.OpenOffset
            offsetY.snapTo(-with(density) { offset.toPx() })
        }
        val spatial = if (expressive) OmniMotion.SpringOpenExpressive else OmniMotion.SpringOpen
        launch { alpha.animateTo(1f, OmniMotion.SpringOpen) }
        launch { scale.animateTo(1f, spatial) }
        launch { offsetY.animateTo(0f, spatial) }
    }

    suspend fun close(reduced: Boolean, density: Density) = coroutineScope {
        if (alpha.value == 0f) return@coroutineScope
        if (reduced) {
            alpha.animateTo(0f, OmniMotion.reducedFade())
            return@coroutineScope
        }
        val target = -with(density) { OmniMotion.CloseOffset.toPx() }
        launch { scale.animateTo(OmniMotion.CLOSE_SCALE, OmniMotion.closeTween()) }
        launch { offsetY.animateTo(target, OmniMotion.closeTween()) }
        alpha.animateTo(0f, OmniMotion.closeTween())
    }
}

/**
 * Overlay root. Composed once when the service connects and kept alive while hidden;
 * each open only flips [OmniBarState.visible] and resets the state.
 */
@Composable
fun OmniBarUI(
    state: OmniBarState,
    onRequestDismiss: () -> Unit,
    /** Called once the close animation has finished (also once at warm start; ignore it then). */
    onExitFinished: () -> Unit,
) {
    OmniBarTheme {
      ProvideBarPalette(rememberBarPalette(state.barStyle)) {
        val reduced = LocalReducedMotion.current
        val density = LocalDensity.current
        val context = LocalContext.current
        val haptics = LocalHapticFeedback.current
        val tracker = remember { OutsideTapTracker() }
        val motion = remember { BarMotion() }
        val visible = state.visible
        val windowWidth = LocalWindowInfo.current.containerSize.width

        // Glass: crossfade the blurred backdrop in (150 ms) once it's ready; tint-only before.
        val backdropReveal = remember { Animatable(0f) }
        val cardOnScreen = remember { mutableStateOf(Offset.Zero) }
        val backdrop = state.backdrop
        LaunchedEffect(backdrop) {
            if (backdrop == null) {
                backdropReveal.snapTo(0f)
            } else {
                backdropReveal.animateTo(1f, if (reduced) OmniMotion.reducedFade() else OmniMotion.backdropFade())
            }
        }
        val glassSource = remember {
            GlassSource(
                backdrop = { state.backdrop },
                reveal = { backdropReveal.value },
                cardOffset = { cardOnScreen.value },
            )
        }

        // Our own Cut / Copy / Paste / Select all menu (the platform one can't show in an
        // overlay window). Hidden when the bar closes.
        val textMenu = remember { BarTextMenuState() }

        val expressiveOpen = LocalBarPalette.current.expressive
        LaunchedEffect(visible) {
            if (visible) {
                motion.open(reduced, density, expressiveOpen)
            } else {
                textMenu.close()
                motion.close(reduced, density)
                onExitFinished()
            }
        }

        // Pick text hides the card (it stays composed: its state and effects keep running)
        // and shows highlights over the real screen instead. The fade is read only inside
        // the card's layer: no recomposition while it runs.
        val picking = state.pickMode
        val cardHidden = state.cardHidden
        val cardPresence = remember { Animatable(1f) }
        LaunchedEffect(cardHidden) {
            cardPresence.animateTo(
                targetValue = if (cardHidden) 0f else 1f,
                animationSpec = when {
                    reduced -> OmniMotion.reducedFade()
                    cardHidden -> OmniMotion.closeTween()
                    else -> OmniMotion.SpringOpen
                },
            )
        }

        // Dim behind the bar: a full-screen black layer
        // whose alpha animates. Nothing goes through the window manager per frame.
        val palette = LocalBarPalette.current
        val dimTarget = when {
            !visible || cardHidden -> 0f
            palette.glass -> GlassTokens.DIM
            state.blurActive -> OmniBackdrop.DIM_WITH_BLUR
            else -> OmniBackdrop.DIM_WITHOUT_BLUR
        }
        val dim = remember { Animatable(0f) }
        LaunchedEffect(dimTarget) {
            dim.animateTo(
                targetValue = dimTarget,
                animationSpec = when {
                    reduced -> OmniMotion.reducedFade()
                    dimTarget > dim.value -> OmniMotion.backdropIn()
                    else -> OmniMotion.closeTween()
                },
            )
        }

        // The window is full-screen and transparent (a fixed size, so the card can change
        // height without relayouting the window). Any tap on the transparent area outside the
        // card dismisses; taps on the card don't. In Pick text the boxes handle every tap.
        ProvideBarTextMenu(textMenu, Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = dim.value }
                .background(OmniColors.bgBase),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { tracker.rootOffset = it.positionInRoot() }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (!state.cardHidden && !tracker.cardBounds.contains(down.position + tracker.rootOffset)) {
                            if (waitForUpOrCancellation() != null) onRequestDismiss()
                        }
                    }
                }
                .padding(horizontal = OmniSpacing.s12)
                .padding(top = OmniSizes.barTopOffset, bottom = OmniSizes.barShadowBlur),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = OmniSizes.barMaxWidth)
                    .fillMaxWidth()
                    .onGloballyPositioned { tracker.cardBounds = it.boundsInRoot() }
                    // The card's resting place on screen (the window's origin is the screen's):
                    // centred, barTopOffset down. From layout only, so the open animation's
                    // movement never makes the glass redraw its backdrop.
                    .onSizeChanged { size ->
                        val resting = Offset(
                            ((windowWidth - size.width) / 2).toFloat(),
                            with(density) { OmniSizes.barTopOffset.toPx() },
                        )
                        if (cardOnScreen.value != resting) cardOnScreen.value = resting
                    }
                    .graphicsLayer {
                        val presence = cardPresence.value.coerceIn(0f, 1f)
                        alpha = motion.alpha.value.coerceIn(0f, 1f) * presence
                        // Pick text: the card shrinks a little as it fades (like closing).
                        val s = motion.scale.value * (OmniMotion.CLOSE_SCALE + (1f - OmniMotion.CLOSE_SCALE) * presence)
                        scaleX = s
                        scaleY = s
                        translationY = motion.offsetY.value
                        transformOrigin = TransformOrigin(0.5f, 0f)
                    },
            ) {
                OmniBarLive(state = state, onRequestDismiss = onRequestDismiss, glass = glassSource)
            }
        }

        AnimatedVisibility(
            visible = picking && visible,
            enter = fadeIn(if (reduced) OmniMotion.reducedFade() else OmniMotion.swapTween()),
            exit = fadeOut(if (reduced) OmniMotion.reducedFade() else OmniMotion.closeTween()),
        ) {
            PickLayer(
                items = state.pickItems,
                selection = state.pickSelection,
                editing = state.pickEditing,
                successKey = state.successKey,
                onToggle = state::togglePick,
                onLongPress = state::editPick,
                onApplyPart = state::applyPickPart,
                onCloseEditor = state::closePickEditor,
                onCopy = {
                    val text = state.pickedText
                    if (!state.closing && text.isNotEmpty()) {
                        copyToClipboard(context, text)
                        haptics.confirm()
                        // Success morph on the Copy button, then the bar closes (OmniBarLive).
                        state.successKey = PickKeys.COPY
                    }
                },
                onBeam = {
                    val text = state.pickedText
                    if (!state.closing && text.isNotEmpty()) {
                        // Back to the bar, which beams and shows the progress in its pill.
                        state.exitPick()
                        state.pendingBeam = text
                    }
                },
                onCancel = state::exitPick,
                onList = state::pickToList,
            )
        }
        }
        }
      }
    }
}

/** The interactive bar shown in the overlay window. All state lives in [OmniBarState]. */
@Composable
private fun OmniBarLive(
    state: OmniBarState,
    onRequestDismiss: () -> Unit,
    glass: GlassSource,
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val haptics = LocalHapticFeedback.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val reduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val shake = remember { Animatable(0f) }
    val closing = state.closing

    // Per open: one tick, and focus + keyboard only for the dashboard preview.
    LaunchedEffect(state.openId) {
        if (state.openId == 0) return@LaunchedEffect
        shake.snapTo(0f)
        haptics.tick()
        if (state.autoFocus) {
            delay(120)
            try {
                focusRequester.requestFocus()
                keyboardController?.show()
            } catch (_: IllegalStateException) {
            }
        } else {
            focusManager.clearFocus(force = true)
        }
    }

    // A slow first scan (huge page) shows "Reading screen…" until its complete result lands.
    LaunchedEffect(state.openId, state.loading) {
        if (state.loading) {
            delay(READING_PILL_DELAY_MS)
            if (state.loading && state.feedback == null) state.feedback = ReadingPreview
        } else if (state.feedback === ReadingPreview) {
            state.feedback = null
        }
    }

    // Hidden: drop focus so the next open starts unfocused.
    LaunchedEffect(state.visible) {
        if (!state.visible) focusManager.clearFocus(force = true)
    }

    // Success morph (180 ms) + hold (260 ms), then close.
    LaunchedEffect(closing) {
        if (closing) {
            delay(OmniMotion.SUCCESS_MORPH_MS + OmniMotion.SUCCESS_HOLD_MS)
            onRequestDismiss()
        }
    }

    // Rescan results and soft errors clear themselves; loading stays until replaced.
    LaunchedEffect(state.feedback) {
        val shown = state.feedback
        // Hard errors keep their Retry button until the user acts.
        if (shown != null && shown.tone != PreviewTone.Loading && shown.tone != PreviewTone.Danger) {
            delay(OmniMotion.FEEDBACK_VISIBLE_MS)
            if (state.feedback === shown) state.feedback = null
        }
    }

    // Live math/command preview (parsed in the state holder when the text changes). In grab
    // mode the input is a filter, so only feedback is shown.
    val preview = state.successPreview ?: state.feedback ?: state.commandPreview
    val previewIsLive = state.successPreview == null && state.feedback == null && state.commandPreview != null

    fun softError(message: String) {
        haptics.reject()
        state.feedback = softErrorPreview(message)
        scope.launch { OmniMotion.shake(shake, density, reduced) }
    }

    fun doRescan() {
        if (state.scanning || state.loading || state.closing) return
        haptics.tick()
        state.scanning = true
        state.feedback = ScanningPreview
        val openId = state.openId
        scope.launch {
            val result = try {
                state.rescan()
            } catch (_: Exception) {
                BarContent.fallback()
            }
            if (state.openId != openId || !state.visible) return@launch
            // One snapshot update: content, scanning flag and the result pill change together.
            val count = ChipParser.countItems(result.chips)
            state.setContent(result)
            state.scanning = false
            state.feedback = when {
                state.grabMode && result.blockCount > 0 -> foundBlocksPreview(result.blockCount)
                state.grabMode -> NothingFoundPreview
                count > 0 -> foundPreview(count)
                // No chip items, but there is text to grab (count shown on "Grab text").
                result.blockCount > 0 -> foundBlocksPreview(result.blockCount)
                else -> NothingFoundPreview
            }
        }
    }

    fun hideKeyboard() {
        keyboardController?.hide()
        focusManager.clearFocus()
    }

    /**
     * pc unlock ("pc unlock", toolbar Unlock): the fingerprint prompt (its own transparent
     * activity) signs and sends the request; the bar closes so the prompt is in front, and the
     * result comes as a Toast.
     */
    fun startPcUnlock() {
        val problem = PcUnlock.problem(appContext)
        when {
            problem != null -> softError(problem)
            !PcUnlock.launch(appContext) -> softError(PcUnlockRules.NO_PROMPT)
            else -> {
                haptics.confirm()
                state.feedback = null
                state.successPreview = successPreview(PcUnlockRules.CONFIRM)
            }
        }
    }

    // Each open: ask the laptop whether it's locked, so the toolbar shows Lock or Unlock.
    LaunchedEffect(state.openId) {
        if (state.openId == 0) return@LaunchedEffect
        val prefs = PreferencesManager(appContext)
        val ip = prefs.laptopIp.trim()
        if (ip.isEmpty()) {
            state.laptopLocked = null
            state.laptopAsleep = false
            return@LaunchedEffect
        }
        val openId = state.openId
        val answer = PcBridgeClient.isLocked(appContext, ip, prefs.laptopPort, prefs.pin)
        // A lock / unlock started meanwhile knows better.
        if (state.openId == openId && !state.laptopBusy && !state.closing) {
            val wasAsleep = state.laptopAsleep
            state.laptopLocked = answer.getOrNull()
            // The Laptop tile and widget show it too.
            LaptopSwitch.remember(appContext, LaptopSwitchRules.fromAnswer(answer))
            // On Wi-Fi but no answer: asleep (or off). Off Wi-Fi is a different, soft error.
            state.laptopAsleep = (answer.exceptionOrNull() as? BeamException)?.failure == BeamFailure.Unreachable
            // Asleep last time, answering now: it woke up.
            if (wasAsleep && answer.isSuccess) OmniAccessibilityService.instance?.laptopWokeUp()
        }
    }

    // ---- Windows 11 laptop: Beam, From PC, laptop commands ----

    /**
     * Delivers a finished laptop request: inline in the bar if it's still this open, else a
     * Toast. Pulled text is copied (and added to History) wherever the bar is, since the
     * user asked for it and the request completed.
     */
    fun deliverLaptop(request: LaptopRequest, openId: Int, outcome: Result<LaptopReply>) {
        // Ghost Keyboard: the laptop window is open; start typing into the text box wherever
        // the bar is now (no text box any more: the laptop window closes again).
        val started = outcome.getOrNull() as? LaptopReply.GhostStarted
        val result = if (started != null && !GhostKeyboardSession.begin(appContext, started.laptop, started.session)) {
            Result.failure(BeamException(BeamFailure.NotSetUp, GhostKeyboard.NO_TARGET))
        } else {
            outcome
        }
        val reply = result.getOrNull()
        if (reply is LaptopReply.Pulled && reply.text.isNotEmpty()) {
            copyToClipboard(appContext, reply.text)
            state.addToHistory(reply.text)
        }
        // The laptop answered: it's awake (and if it was asleep, it just woke up).
        if (reply != null && state.laptopAsleep) OmniAccessibilityService.instance?.laptopWokeUp()
        if (reply != null) state.laptopAsleep = false
        // Lock / Unlock button: the laptop is locked now.
        if (reply != null && request.locksLaptop) state.laptopLocked = true
        if (reply != null && request.locksLaptop) LaptopSwitch.remember(appContext, LaptopLock.LOCKED)
        // It already was: pc unlock takes over, but only in the open the user tapped in.
        if (reply == LaptopReply.IsLocked && state.visible && state.openId == openId) {
            state.laptopBusy = false
            state.feedback = null
            startPcUnlock()
            return
        }
        if (!state.visible) {
            // Nothing of ours is on screen any more, so a Toast is allowed.
            val message = result.fold({ it.label }, { it.beamMessage })
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
            return
        }
        if (state.openId != openId) {
            // The bar was closed and reopened meanwhile: report without closing it.
            state.feedback = result.fold(
                { done ->
                    if (done.isEmptyPull) {
                        softErrorPreview(done.label)
                    } else {
                        PreviewUi(done.label, PreviewTone.Result, done.icon, showEnterHint = false)
                    }
                },
                { softErrorPreview(it.beamMessage) },
            )
            return
        }
        state.laptopBusy = false
        result.fold(
            onSuccess = { done ->
                if (done.isEmptyPull) {
                    // Soft: warning pill, the bar stays open.
                    softError(done.label)
                } else {
                    haptics.confirm()
                    state.feedback = null
                    state.successPreview = successPreview(done.label)
                }
            },
            onFailure = { error ->
                if (error.isSoftBeamFailure) {
                    softError(error.beamMessage)
                } else {
                    haptics.reject()
                    state.feedback = hardErrorPreview(error.beamMessage)
                }
            },
        )
    }

    /**
     * Runs [request] against the laptop. Loading shows in the preview pill; the request runs
     * in the app-level scope so it finishes even if the bar is dismissed.
     */
    fun runLaptop(request: LaptopRequest) {
        if (state.closing || state.laptopBusy) return
        if (request is LaptopRequest.Beam && request.text.isBlank()) {
            softError(CLIPBOARD_EMPTY)
            return
        }
        val prefs = PreferencesManager(appContext)
        val ip = prefs.laptopIp.trim()
        if (ip.isEmpty()) {
            softError(PcBridgeRules.NOT_SET_UP)
            return
        }
        val port = prefs.laptopPort
        val pin = prefs.pin
        state.laptopBusy = true
        state.lastLaptopRequest = request
        state.feedback = laptopLoadingPreview(request, prefs.laptopName(ip))
        val openId = state.openId
        PcBridgeClient.appScope.launch {
            val result: Result<LaptopReply> = when (request) {
                is LaptopRequest.Beam ->
                    PcBridgeClient.send(appContext, ip, port, pin, request.text).map { LaptopReply.Beamed }
                LaptopRequest.Pull -> PcBridgeClient.pull(appContext, ip, port, pin).fold(
                    onSuccess = { clip ->
                        when (clip) {
                            is PulledClip.Text -> Result.success(LaptopReply.Pulled(clip.text, clip.picturesSupported))
                            // Saved and copied here, wherever the bar is by now (like pulled text).
                            is PulledClip.Picture -> SnapImages.keepFromLaptop(appContext, clip.picture.bytes, clip.picture.mime)
                                .map { LaptopReply.PulledPicture }
                        }
                    },
                    onFailure = { Result.failure(it) },
                )
                is LaptopRequest.BeamPicture -> SnapImages.prepare(appContext, request.uri).fold(
                    onSuccess = { picture ->
                        PcBridgeClient.sendPicture(appContext, ip, port, pin, picture).map { LaptopReply.SentPicture }
                    },
                    onFailure = { Result.failure(it) },
                )
                is LaptopRequest.Run ->
                    PcBridgeClient.command(appContext, ip, port, pin, request.command.cmd, request.command.arg)
                        .map { LaptopReply.Ran(it) }
                is LaptopRequest.Ghost -> {
                    val laptop = GhostLaptop(ip, port, pin)
                    GhostClient.start(appContext, laptop, request.app).map { LaptopReply.GhostStarted(laptop, it) }
                }
                // Waits for a laptop that was just woken (Wi-Fi reconnecting), up to 25 s.
                LaptopRequest.LockOrUnlock -> PcBridgeClient.waitForLaptop(appContext, ip, port, pin).fold(
                    onSuccess = { locked ->
                        if (locked) {
                            Result.success(LaptopReply.IsLocked)
                        } else {
                            PcBridgeClient.command(appContext, ip, port, pin, LaptopCommand.LOCK, "").map { LaptopReply.Ran(it) }
                        }
                    },
                    onFailure = { Result.failure(it) },
                )
            }
            withContext(Dispatchers.Main) { deliverLaptop(request, openId, result) }
        }
    }

    /**
     * Toolbar Lock / Unlock: does what the button shows. Before the laptop has answered (or
     * when it couldn't), it asks first and then locks it, or unlocks it if it's locked.
     */
    fun lockOrUnlockLaptop() {
        if (state.closing || state.laptopBusy) return
        when (state.laptopLocked) {
            null -> runLaptop(LaptopRequest.LockOrUnlock)
            false -> runLaptop(LaptopRequest.Run(LaptopCommand.lock))
            true -> startPcUnlock()
        }
    }

    /** Sends [text] to the laptop clipboard. */
    fun beam(text: String) = runLaptop(LaptopRequest.Beam(text))

    /** Toolbar "From PC", "pull", "from pc": laptop clipboard → phone. */
    fun pullFromPc() = runLaptop(LaptopRequest.Pull)

    fun beamClipboard() {
        if (state.closing || state.laptopBusy) return
        // A copied picture goes as a picture (its text form would only be a content:// address).
        SnapImages.clipboardPicture(context)?.let {
            runLaptop(LaptopRequest.BeamPicture(it))
            return
        }
        val text = readClipboardText(context)
        if (text.isNullOrBlank()) softError(CLIPBOARD_EMPTY) else beam(text)
    }

    /**
     * "snap" / its chips: the camera (or the photo picker) opens in Omni-Bar's small Snap
     * screen, which sends the picture and shows the progress; the bar closes so it's in front.
     */
    fun startSnap(mode: SnapMode, chipKey: String?) {
        if (state.closing) return
        val problem = SnapActivity.problem(appContext)
        when {
            problem != null -> softError(problem)
            !SnapActivity.launch(appContext, mode) -> softError(SnapRules.NO_CAMERA)
            else -> {
                haptics.confirm()
                state.feedback = null
                if (chipKey != null) {
                    state.successKey = chipKey
                } else {
                    state.successPreview = successPreview(SnapChips.OPENING_CAMERA)
                }
            }
        }
    }

    /** Toolbar Beam / Beam Clipboard chip: the input text if any, else the clipboard. */
    fun beamInputOrClipboard() {
        val input = state.text.trim()
        if (input.isNotEmpty()) beam(input) else beamClipboard()
    }

    /** Grab list Beam: the block in selection mode, else every shown block. */
    fun beamGrab() {
        val shown = state.copyableBlocks
        val selected = shown.firstOrNull { it.text == state.selectingKey }
        beam(selected?.text ?: TextBlocks.join(shown))
    }

    fun retryLaptop() {
        val request = state.lastLaptopRequest ?: return
        haptics.tick()
        state.feedback = null
        runLaptop(request)
    }

    fun succeed(key: String) {
        haptics.confirm()
        state.feedback = null
        state.successKey = key
    }

    /**
     * Ghost Keyboard chip / "ghost": stops a running session, else opens the laptop's window
     * for the text box that was focused when the bar opened. The bar then closes (success
     * morph) so the app has focus again, and the session starts.
     */
    fun toggleGhost(chipKey: String?) {
        if (state.closing || state.laptopBusy) return
        if (GhostKeyboardSession.isRunning) {
            GhostKeyboardSession.stopFromPhone()
            if (chipKey != null) {
                succeed(chipKey)
            } else {
                haptics.confirm()
                state.feedback = null
                state.successPreview = successPreview(GhostKeyboard.STOPPED)
            }
            return
        }
        val target = GhostKeyboardSession.pendingTarget
        if (target == null) {
            softError(GhostKeyboard.unavailableMessage(GhostKeyboardSession.passwordFocused))
            return
        }
        runLaptop(LaptopRequest.Ghost(target.appLabel))
    }

    fun onChip(ui: ChipUi) {
        if (state.closing) return
        val chip = state.chips.firstOrNull { it.id == ui.key } ?: return
        when (chip.action) {
            ChipAction.COPY -> {
                copyToClipboard(context, chip.value)
                succeed(chip.id)
            }
            ChipAction.WHATSAPP ->
                if (SystemActions.openWhatsApp(context, chip.value)) succeed(chip.id) else softError("WhatsApp not found")
            ChipAction.OPEN_WIFI ->
                if (SystemActions.openInternetPanel(context)) succeed(chip.id) else softError("Couldn't open the Wi-Fi panel")
            ChipAction.RESCAN -> doRescan()
            ChipAction.BEAM_TO_PC -> beam(chip.value)
            ChipAction.BEAM_CLIPBOARD -> beamInputOrClipboard()
            ChipAction.OPEN_ON_LAPTOP -> runLaptop(LaptopRequest.Run(LaptopCommand.open(chip.value)))
            ChipAction.GHOST_KEYBOARD -> toggleGhost(chip.id)
        }
    }

    /** Typed link chips: Open on Phone (app-first, like Enter) or Open on Laptop; snap's Camera / Photos. */
    fun onLinkChip(ui: ChipUi) {
        if (state.closing) return
        when (ui.key) {
            SnapChips.CAMERA -> return startSnap(SnapMode.Camera, ui.key)
            SnapChips.PHOTOS -> return startSnap(SnapMode.Photos, ui.key)
        }
        val link = state.command as? Command.OpenLink ?: return
        when (ui.key) {
            LinkChips.PHONE ->
                if (SystemActions.openLink(context, link.url)) succeed(ui.key) else softError(CommandRouter.NO_APP_FOR_LINK)
            LinkChips.LAPTOP -> runLaptop(LaptopRequest.Run(LaptopCommand.open(link.url)))
        }
    }

    fun openGrab() {
        if (state.closing || state.grabCount == 0) return
        haptics.tick()
        hideKeyboard()
        state.text = ""
        state.feedback = null
        state.selectingKey = null
        state.grabMode = true
    }

    /**
     * "Grab text": highlights over the real screen. If the last read found a web page still
     * building its tree (or nothing to pick), the card fades out and the screen is read again
     * with the bar out of the way (the app is only readable then), and the highlights appear
     * once it's read. Nothing to pick even then: the card comes back with a soft error.
     */
    fun openPick() {
        if (state.closing || state.scanning || state.pickPreparing) return
        haptics.tick()
        hideKeyboard()
        if (state.pickItems.isNotEmpty() && !state.webSparse) {
            state.enterPick()
            return
        }
        val openId = state.openId
        state.feedback = null
        state.pickPreparing = true
        scope.launch {
            // Let the card fade out first (the read hides the window at once).
            delay(OmniMotion.CLOSE_MS.toLong())
            val result = try {
                state.rescan()
            } catch (_: Exception) {
                null
            }
            if (state.openId != openId || !state.visible) return@launch
            if (result != null) state.setContent(result)
            if (state.pickItems.isNotEmpty()) {
                state.enterPick()
            } else {
                state.pickPreparing = false
                softError(NOTHING_TO_PICK)
            }
        }
    }

    // Pick text's Beam: it hands the text back to the bar, which beams it here so the
    // loading / result pill shows as for any other beam.
    LaunchedEffect(state.pendingBeam) {
        val text = state.pendingBeam ?: return@LaunchedEffect
        state.pendingBeam = null
        beam(text)
    }

    // The bar is hidden while picking: its keyboard goes too.
    LaunchedEffect(state.pickMode) {
        if (state.pickMode) hideKeyboard()
    }

    fun closeGrab() {
        if (state.closing) return
        haptics.tick()
        state.text = ""
        state.feedback = null
        state.selectingKey = null
        state.grabMode = false
    }

    fun copyGrab(value: String, key: String) {
        if (state.closing || value.isEmpty()) return
        copyToClipboard(context, value)
        succeed(key)
    }

    val submit: () -> Unit = submit@{
        if (state.closing) return@submit
        if (state.grabMode) {
            // Enter while filtering just dismisses the keyboard so the list is visible.
            hideKeyboard()
            return@submit
        }
        fun done(label: String) {
            haptics.confirm()
            state.feedback = null
            state.successPreview = successPreview(label)
        }
        when (val command = state.command) {
            Command.Empty -> Unit
            is Command.Text -> {
                copyToClipboard(context, command.value)
                state.addToHistory(command.value)
                done("Copied")
            }
            is Command.Math -> {
                val value = command.clipboardValue
                copyToClipboard(context, value)
                state.addToHistory(value)
                done("Copied $value")
            }
            is Command.MathError -> softError(command.preview)
            is Command.Invalid -> softError(command.preview)
            is Command.Beam -> beam(command.text)
            // "pc" itself is the input, so this always beams the clipboard.
            Command.BeamClipboard -> beamClipboard()
            Command.PullFromPc -> pullFromPc()
            is Command.Laptop -> runLaptop(LaptopRequest.Run(command.command))
            Command.Ghost -> toggleGhost(chipKey = null)
            Command.PcUnlock -> startPcUnlock()
            Command.Snap -> startSnap(SnapMode.Camera, chipKey = null)
            is Command.WhatsApp, is Command.OpenSettings, is Command.Timer, is Command.Search, is Command.OpenLink ->
                when (val outcome = CommandRouter.execute(context, command)) {
                    is CommandOutcome.Done -> done(outcome.label)
                    is CommandOutcome.SoftError -> softError(outcome.message)
                }
        }
    }

    fun onHistoryChip(ui: ChipUi) {
        if (state.closing) return
        val value = ui.key.removePrefix(OmniBarState.HISTORY_KEY_PREFIX)
        copyToClipboard(context, value)
        state.addToHistory(value)
        // The new front item keeps the same key, so the tapped chip shows the morph.
        succeed(ui.key)
    }

    fun onHistoryLongPress(ui: ChipUi) {
        if (state.closing) return
        haptics.tick()
        state.removeFromHistory(ui.key.removePrefix(OmniBarState.HISTORY_KEY_PREFIX))
    }

    fun toggleRecent() {
        if (state.closing || state.history.isEmpty()) return
        haptics.tick()
        state.showRecent = !state.showRecent
    }

    OmniBarCard(
        input = state.text,
        onInputChange = {
            if (!state.closing) {
                state.text = it
                if (state.feedback?.tone != PreviewTone.Loading) state.feedback = null
            }
        },
        onClear = { if (!state.closing) state.text = "" },
        onSubmit = submit,
        preview = preview,
        // Tapping the live preview does the same as Enter (also for errors: it shakes).
        onPreviewClick = if (previewIsLive) submit else null,
        onPreviewAction = if (state.feedback?.actionLabel != null && !state.laptopBusy) ::retryLaptop else null,
        onBeam = if (state.laptopBusy || closing) null else ::beamInputOrClipboard,
        onPull = if (state.laptopBusy || closing) null else ::pullFromPc,
        laptopLocked = state.laptopLocked == true,
        laptopAsleep = state.laptopAsleep && state.laptopLocked == null,
        onLaptopLock = if (state.laptopBusy || closing) null else ::lockOrUnlockLaptop,
        chips = state.chipUis,
        onChipClick = ::onChip,
        linkChips = state.linkChips,
        onLinkChipClick = ::onLinkChip,
        onClose = {
            haptics.tick()
            onRequestDismiss()
        },
        interactive = true,
        focusRequester = focusRequester,
        elevated = true,
        translucent = state.blurActive,
        glass = glass,
        showToolbar = true,
        chipsCaption = state.chipsCaption,
        successKey = state.successKey,
        onRescan = if (state.scanning || state.loading || closing) null else ::doRescan,
        inputOffsetPx = { shake.value },
        loading = state.loading,
        historyChips = state.historyChips,
        showRecent = state.showRecent,
        onToggleRecent = ::toggleRecent,
        onHistoryClick = ::onHistoryChip,
        onHistoryLongClick = ::onHistoryLongPress,
        grabCount = state.grabCount,
        grabAnyway = state.webSparse,
        onGrab = ::openPick,
        grabMode = state.grabMode,
        placeholder = if (state.grabMode) GRAB_PLACEHOLDER else PLACEHOLDER,
        grabPanel = {
            GrabPanel(
                blocks = state.visibleBlocks,
                demoted = state.visibleDemoted,
                showDemoted = state.showDemoted,
                onToggleDemoted = {
                    if (!state.closing) {
                        haptics.tick()
                        state.showDemoted = !state.showDemoted
                    }
                },
                query = state.text,
                successKey = state.successKey,
                selectingKey = state.selectingKey,
                interactive = !state.closing,
                onBack = ::closeGrab,
                onBeam = ::beamGrab,
                beaming = state.laptopBusy,
                onCopyAll = { copyGrab(TextBlocks.join(state.copyableBlocks), GrabKeys.COPY_ALL) },
                onBlockTap = { block -> copyGrab(block.text, GrabKeys.block(block)) },
                onBlockLongPress = { block ->
                    if (!state.closing) {
                        haptics.tick()
                        hideKeyboard()
                        state.selectingKey = block.text
                    }
                },
                onCopySelection = { block, selected -> copyGrab(selected, GrabKeys.selection(block)) },
            )
        },
    )
}

// ---------------------------------------------------------------------------------------------
// Card (shared by the overlay and the dashboard mini render)
// ---------------------------------------------------------------------------------------------

private class LastValue<T : Any> {
    var value: T? = null
}

@Composable
fun OmniBarCard(
    input: String,
    onInputChange: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
    preview: PreviewUi?,
    onPreviewClick: (() -> Unit)?,
    chips: List<ChipUi>,
    onChipClick: ((ChipUi) -> Unit)?,
    onClose: (() -> Unit)?,
    interactive: Boolean,
    focusRequester: FocusRequester?,
    elevated: Boolean,
    modifier: Modifier = Modifier,
    /** 94% alpha only while cross-window blur is active; otherwise fully opaque. */
    translucent: Boolean = false,
    /** Glass backdrop source (Glass palette only); null draws tint-only glass. */
    glass: GlassSource? = null,
    showToolbar: Boolean = true,
    /** One-line caption above the chips (empty-screen fallback). */
    chipsCaption: String? = null,
    /** Chip currently showing its success morph. */
    successKey: String? = null,
    /** Toolbar Re-scan; null hides it (or disables it while a scan runs). */
    onRescan: (() -> Unit)? = null,
    /** Horizontal error-shake offset of the input pill, read in the draw phase. */
    inputOffsetPx: () -> Float = { 0f },
    /** First scan still running: show shimmer placeholder chips. */
    loading: Boolean = false,
    /** The preview pill's text button (e.g. Retry after a hard beam error). */
    onPreviewAction: (() -> Unit)? = null,
    /** Toolbar Beam; null disables it (e.g. while a beam is in flight). */
    onBeam: (() -> Unit)? = null,
    /** Toolbar From PC (laptop clipboard → phone); null disables it. */
    onPull: (() -> Unit)? = null,
    /** The laptop is locked: the toolbar's lock button reads Unlock instead of Lock. */
    laptopLocked: Boolean = false,
    /** The laptop didn't answer: the button reads Asleep (tap: wait for it to be woken, then lock / unlock). */
    laptopAsleep: Boolean = false,
    /** Toolbar Lock / Unlock; null disables it. */
    onLaptopLock: (() -> Unit)? = null,
    /** Recent copies; empty hides the "Recent" toggle. */
    historyChips: List<ChipUi> = emptyList(),
    showRecent: Boolean = false,
    onToggleRecent: (() -> Unit)? = null,
    onHistoryClick: ((ChipUi) -> Unit)? = null,
    onHistoryLongClick: ((ChipUi) -> Unit)? = null,
    /** Number of grabbable text blocks; 0 hides the "Grab text" button unless [grabAnyway]. */
    grabCount: Int = 0,
    /** Show "Grab text" even with no blocks yet (a web page still loading its text). */
    grabAnyway: Boolean = false,
    onGrab: (() -> Unit)? = null,
    /** Shows [grabPanel] in place of the preview and chips. */
    grabMode: Boolean = false,
    placeholder: String = PLACEHOLDER,
    grabPanel: @Composable () -> Unit = {},
    /** Typed link: Open on Phone / Open on Laptop under the preview pill; empty hides them. */
    linkChips: List<ChipUi> = emptyList(),
    onLinkChipClick: ((ChipUi) -> Unit)? = null,
) {
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val palette = LocalBarPalette.current
    val lastPreview = remember { LastValue<PreviewUi>() }
    if (preview != null) lastPreview.value = preview
    val lastLinkChips = remember { LastValue<List<ChipUi>>() }
    if (linkChips.isNotEmpty()) lastLinkChips.value = linkChips
    val cardColor = animateColorAsState(
        targetValue = if (translucent) palette.cardColor else palette.cardColorOpaque,
        animationSpec = OmniMotion.swapTween(),
        label = "cardColor",
    )
    val reveal = remember { CardReveal() }
    val slidePx = remember(density) { with(density) { OmniMotion.RevealSlide.toPx() } }

    // Expand/collapse: the list is laid out at its final size at once; only the drawn card
    // height (and the fades) animate, so nothing re-measures during the animation.
    LaunchedEffect(grabMode) {
        if (grabMode) {
            reveal.panelMode = true
            if (reduced) reveal.progress.snapTo(1f) else reveal.progress.animateTo(1f, OmniMotion.SpringLayoutFloat)
        } else if (reveal.panelMode) {
            if (reduced) reveal.progress.snapTo(0f) else reveal.progress.animateTo(0f, OmniMotion.collapseTween())
            reveal.panelMode = false
        }
    }

    val showGrab = grabCount > 0 || grabAnyway
    val compactVisible = loading || chips.isNotEmpty() || showGrab || historyChips.isNotEmpty()
    val compactContent: @Composable () -> Unit = {
        GrabSection(visible = compactVisible) {
            Column(verticalArrangement = Arrangement.spacedBy(OmniSpacing.s8)) {
                AnimatedVisibility(
                    visible = showGrab,
                    enter = if (reduced) fadeIn(OmniMotion.reducedFade()) else expandVertically(OmniMotion.SpringLayout) + fadeIn(),
                    exit = if (reduced) fadeOut(OmniMotion.reducedFade()) else shrinkVertically(OmniMotion.SpringLayout) + fadeOut(),
                ) {
                    GrabTextButton(count = grabCount, onClick = if (interactive && !grabMode) onGrab else null)
                }
                AnimatedVisibility(
                    visible = chipsCaption != null,
                    enter = if (reduced) fadeIn(OmniMotion.reducedFade()) else expandVertically(OmniMotion.SpringLayout) + fadeIn(),
                    exit = if (reduced) fadeOut(OmniMotion.reducedFade()) else shrinkVertically(OmniMotion.SpringLayout) + fadeOut(),
                ) {
                    Text(
                        text = chipsCaption ?: OmniBarState.FALLBACK_CAPTION,
                        style = OmniType.rowCaption.inBar,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(start = OmniSpacing.s4),
                    )
                }
                // Shimmer placeholders while the first scan runs, then the results animate in
                // (the chip row staggers its chips on first appearance).
                AnimatedContent(
                    targetState = loading,
                    transitionSpec = {
                        val spec = if (reduced) OmniMotion.reducedFade<Float>() else OmniMotion.swapTween()
                        (fadeIn(spec) togetherWith fadeOut(spec)).using(
                            SizeTransform(clip = false) { _, _ -> if (reduced) snap() else OmniMotion.SpringLayout }
                        )
                    },
                    label = "chipsLoading",
                ) { isLoading ->
                    if (isLoading) {
                        ShimmerChips()
                    } else if (chips.isNotEmpty() || historyChips.isNotEmpty()) {
                        // "Recent" is the row's last chip, so it scrolls with the others and
                        // never sits on top of them.
                        ChipRow(
                            chips = chips,
                            onChipClick = if (interactive && !grabMode) onChipClick else null,
                            fadeStartEdge = interactive,
                            userScrollEnabled = interactive,
                            successKey = successKey,
                            trailing = if (historyChips.isNotEmpty()) {
                                {
                                    RecentChip(
                                        on = showRecent,
                                        onClick = if (interactive && !grabMode) onToggleRecent else null,
                                    )
                                }
                            } else {
                                null
                            },
                        )
                    }
                }
                AnimatedVisibility(
                    visible = showRecent && historyChips.isNotEmpty(),
                    enter = if (reduced) fadeIn(OmniMotion.reducedFade()) else expandVertically(OmniMotion.SpringLayout) + fadeIn(),
                    exit = if (reduced) fadeOut(OmniMotion.reducedFade()) else shrinkVertically(OmniMotion.SpringLayout) + fadeOut(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = RECENT_LABEL,
                            style = OmniType.caption.inBar,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(start = OmniSpacing.s4, end = OmniSpacing.s8),
                        )
                        ChipRow(
                            chips = historyChips,
                            onChipClick = if (interactive && !grabMode) onHistoryClick else null,
                            onChipLongClick = if (interactive && !grabMode) onHistoryLongClick else null,
                            modifier = Modifier.weight(1f),
                            fadeStartEdge = interactive,
                            userScrollEnabled = interactive,
                            successKey = successKey,
                        )
                    }
                }
            }
        }
    }

    // Flex: the toolbar floats in its own pill under the card. It stays inside this composable
    // (so inside the bar's tap area: tapping it never counts as "outside") and follows the
    // card's revealed bottom edge like the docked toolbar does.
    val floatingToolbar = showToolbar && palette.expressive
    Column(modifier = modifier.fillMaxWidth()) {
    Box(modifier = Modifier.fillMaxWidth()) {
    // The card's chrome (shadow, glass backdrop, tint, grain, border) lives in its own
    // offscreen layer behind the content, grown by the shadow's reach so the shadow isn't
    // clipped. It's rendered once and reused: typing, chips and pills never redraw it, and
    // the open/close animation only moves layers. It redraws only when the expand height,
    // the glass crossfade or the card colour change.
    val shadowReach = if (palette.glass) GlassFixed.shadowBlur else OmniSizes.barShadowBlur
    Spacer(
        modifier = Modifier
            .matchParentSize()
            .outset(shadowReach)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .padding(shadowReach)
            .then(
                if (palette.glass) {
                    Modifier.glassChrome(
                        palette = palette,
                        shape = palette.cardShape,
                        elevated = elevated,
                        source = glass ?: GlassSource.Preview,
                        hiddenPx = reveal::deficit,
                    )
                } else {
                    Modifier.cardChrome(
                        shape = palette.cardShape,
                        elevated = elevated,
                        color = { cardColor.value },
                        hiddenPx = reveal::deficit,
                        border = palette.cardBorder,
                    )
                }
            ),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(OmniSpacing.s16),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(OmniSpacing.s12)) {
            InputPill(
                value = input,
                onValueChange = onInputChange,
                onClear = onClear,
                onSubmit = onSubmit,
                interactive = interactive,
                focusRequester = focusRequester,
                placeholder = placeholder,
                modifier = Modifier.graphicsLayer { translationX = inputOffsetPx() },
            )

            AnimatedVisibility(
                visible = preview != null,
                enter = if (reduced) {
                    fadeIn(OmniMotion.reducedFade())
                } else {
                    expandVertically(OmniMotion.SpringLayout) + fadeIn(OmniMotion.SpringLayoutFloat)
                },
                exit = if (reduced) {
                    fadeOut(OmniMotion.reducedFade())
                } else {
                    shrinkVertically(OmniMotion.SpringLayout) + fadeOut(OmniMotion.SpringLayoutFloat)
                },
            ) {
                val shown = preview ?: lastPreview.value
                if (shown != null) {
                    val tappable = shown.tone != PreviewTone.Loading && shown.tone != PreviewTone.Success
                    PreviewPill(
                        preview = shown,
                        onClick = if (interactive && tappable) onPreviewClick else null,
                        onAction = if (interactive) onPreviewAction else null,
                    )
                }
            }

            // Typed link: its two chips sit right under the input and its preview.
            AnimatedVisibility(
                visible = linkChips.isNotEmpty(),
                enter = if (reduced) fadeIn(OmniMotion.reducedFade()) else expandVertically(OmniMotion.SpringLayout) + fadeIn(),
                exit = if (reduced) fadeOut(OmniMotion.reducedFade()) else shrinkVertically(OmniMotion.SpringLayout) + fadeOut(),
            ) {
                ChipRow(
                    chips = linkChips.ifEmpty { lastLinkChips.value.orEmpty() },
                    onChipClick = if (interactive) onLinkChipClick else null,
                    fadeStartEdge = interactive,
                    userScrollEnabled = interactive,
                    successKey = successKey,
                )
            }

            if (reveal.panelMode) {
                // Grab list at its final size; the compact content rides on top (zero layout
                // height) fading out, and the whole section is clipped to the revealed height.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            clip = true
                            shape = TopClipShape(reveal.panelHeight - reveal.deficit())
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { reveal.panelHeight = it.height }
                            .graphicsLayer {
                                val p = reveal.progress.value
                                alpha = p.coerceIn(0f, 1f)
                                translationY = (1f - p) * slidePx
                            },
                    ) {
                        grabPanel()
                    }
                    if (compactVisible) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .measureCompact(reveal, overlay = true)
                                .graphicsLayer { alpha = (1f - reveal.progress.value).coerceIn(0f, 1f) },
                        ) {
                            compactContent()
                        }
                    }
                }
            } else if (compactVisible) {
                Box(modifier = Modifier.fillMaxWidth().measureCompact(reveal, overlay = false)) {
                    compactContent()
                }
            }
        }

        if (showToolbar && !floatingToolbar) {
            // Follows the revealed bottom edge of the card during expand/collapse.
            Column(modifier = Modifier.graphicsLayer { translationY = -reveal.deficit() }) {
                Spacer(Modifier.height(OmniSpacing.s8))
                BarToolbar(
                    onBeam = if (interactive) onBeam else null,
                    onPull = if (interactive) onPull else null,
                    laptopLocked = laptopLocked,
                    laptopAsleep = laptopAsleep,
                    onLaptopLock = if (interactive) onLaptopLock else null,
                    onRescan = if (interactive) onRescan else null,
                    onClose = if (interactive) onClose else null,
                )
            }
        }
    }
    }
    if (floatingToolbar) {
        Column(modifier = Modifier.graphicsLayer { translationY = -reveal.deficit() }) {
            Spacer(Modifier.height(FLEX_TOOLBAR_GAP))
            FloatingBarToolbar(
                onBeam = if (interactive) onBeam else null,
                onPull = if (interactive) onPull else null,
                laptopLocked = laptopLocked,
                laptopAsleep = laptopAsleep,
                onLaptopLock = if (interactive) onLaptopLock else null,
                onRescan = if (interactive) onRescan else null,
                onClose = if (interactive) onClose else null,
            )
        }
    }
    }
}

/** Lays this out [by] larger on every side than its constraints, centred on the same spot. */
private fun Modifier.outset(by: Dp): Modifier = layout { measurable, constraints ->
    val px = by.roundToPx()
    val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth + px * 2, constraints.maxHeight + px * 2))
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(-px, -px) }
}

/**
 * Expand/collapse state of the card. [progress] 0 = compact, 1 = Grab list. While
 * [panelMode] the card is laid out at the list's size and [deficit] pixels of it are hidden.
 */
@Stable
private class CardReveal {
    val progress = Animatable(0f)
    var panelMode by mutableStateOf(false)
    var compactHeight by mutableIntStateOf(0)
    var panelHeight by mutableIntStateOf(0)

    /** Laid-out height not yet revealed (negative when the compact content is taller). */
    fun deficit(): Float =
        if (!panelMode) 0f else (panelHeight - compactHeight) * (1f - progress.value)
}

/** Records the compact content's natural height; as an overlay it takes no layout height. */
private fun Modifier.measureCompact(reveal: CardReveal, overlay: Boolean): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(
        if (overlay) constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity) else constraints
    )
    reveal.compactHeight = placeable.height
    layout(placeable.width, if (overlay) 0 else placeable.height) { placeable.place(0, 0) }
}

/** Clips to the top [heightPx] of the layer. */
private data class TopClipShape(val heightPx: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rectangle(Rect(0f, 0f, size.width, heightPx.coerceAtLeast(0f)))
}

/**
 * Card background, shadow, hairline and top highlight, drawn at the laid-out height minus
 * [hiddenPx] (read in the draw phase), so expand/collapse only redraws.
 */
private fun Modifier.cardChrome(
    shape: Shape,
    elevated: Boolean,
    color: () -> Color,
    hiddenPx: () -> Float,
    /** Hairline + top highlight (Obsidian); Flex's tonal card has none. */
    border: Boolean = true,
): Modifier = drawWithCache {
    val hairlinePx = OmniSizes.hairline.toPx()
    // Blurred once, drawn nine-sliced: a height change never re-blurs.
    val cornerPx = (shape.createOutline(size, layoutDirection, this) as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f
    val shadow = ShadowNinePatch.of(cornerPx, OmniSizes.barShadowBlur.toPx(), OmniColors.barShadow)
    val stroke = Stroke(hairlinePx)
    onDrawWithContent {
        val height = (size.height - hiddenPx()).coerceAtLeast(0f)
        val outline = shape.createOutline(Size(size.width, height), layoutDirection, this)
        if (elevated) shadow.draw(this, 0f, 0f, size.width, height, outsideOnly = false)
        drawOutline(outline, color())
        drawContent()
        if (!border) return@onDrawWithContent
        val inner = shape.createOutline(
            Size((size.width - hairlinePx).coerceAtLeast(0f), (height - hairlinePx).coerceAtLeast(0f)),
            layoutDirection,
            this,
        )
        val highlight = Brush.verticalGradient(
            0f to OmniColors.edgeHighlight,
            TOP_HIGHLIGHT_FRACTION to OmniColors.edgeHighlight.copy(alpha = 0f),
            startY = 0f,
            endY = height,
        )
        translate(hairlinePx / 2f, hairlinePx / 2f) {
            drawOutline(inner, OmniColors.hairline, style = stroke)
            drawOutline(inner, highlight, style = stroke)
        }
    }
}

private const val TOP_HIGHLIGHT_FRACTION = 0.3f

@Composable
private fun InputPill(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
    interactive: Boolean,
    focusRequester: FocusRequester?,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalReducedMotion.current
    val palette = LocalBarPalette.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val textMenu = LocalBarTextMenu.current
    var focused by remember { mutableStateOf(false) }

    // The field keeps its own selection so Paste can insert at the cursor; the text itself
    // always follows [value] (external changes such as Clear or Grab mode win).
    var fieldState by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val fieldValue = fieldState.copy(text = value)
    SideEffect {
        if (fieldValue.selection != fieldState.selection || fieldValue.composition != fieldState.composition) {
            fieldState = fieldValue
        }
    }
    var lastText by remember(value) { mutableStateOf(value) }
    fun update(next: TextFieldValue) {
        fieldState = next
        if (next.text != lastText) {
            lastText = next.text
            // Typing (or a paste) hides the selection menu.
            textMenu?.close()
            onValueChange(next.text)
        }
    }

    // Paste pill: only checks whether the clipboard holds text (its description, not the
    // content). Re-checked when our window gains focus (each open) and when the clip changes.
    var clipHasText by remember { mutableStateOf(false) }
    if (interactive) {
        val windowInfo = LocalWindowInfo.current
        DisposableEffect(context) {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            val listener = ClipboardManager.OnPrimaryClipChangedListener { clipHasText = clipboardHasText(context) }
            clipboard?.addPrimaryClipChangedListener(listener)
            onDispose { clipboard?.removePrimaryClipChangedListener(listener) }
        }
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(windowInfo, context) {
            snapshotFlow { windowInfo.isWindowFocused }.collect { windowFocused ->
                if (windowFocused) clipHasText = clipboardHasText(context)
                // The bar opens as not focusable while the screen is read: a tap on the field
                // in that moment focuses it first, and the keyboard follows once the window
                // has focus.
                if (windowFocused && focused) keyboard?.show()
            }
        }
    }
    val showPaste = interactive && value.isEmpty() && clipHasText
    fun paste() {
        // The only clipboard read: at tap time, while the bar window has focus.
        val clip = readClipboardText(context)
        if (clip.isNullOrEmpty()) {
            haptics.reject()
            clipHasText = false
            return
        }
        haptics.tick()
        val current = fieldValue
        val start = current.selection.min
        val text = current.text.replaceRange(start, current.selection.max, clip)
        update(TextFieldValue(text, TextRange(start + clip.length)))
    }

    // Obsidian: hairline → hairlineStrong. Glass: no border, accent ring while focused.
    val borderColor = animateColorAsState(
        targetValue = when {
            focused -> palette.innerFocusBorder
            else -> palette.innerBorder ?: palette.innerFocusBorder.copy(alpha = 0f)
        },
        animationSpec = OmniMotion.swapTween(),
        label = "inputBorder",
    )
    val textStyle = remember(palette) { palette.type(OmniType.input).copy(color = palette.textPrimary) }

    BasicTextField(
        value = fieldValue,
        onValueChange = ::update,
        modifier = modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused },
        enabled = interactive,
        textStyle = textStyle,
        singleLine = true,
        cursorBrush = SolidColor(palette.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (palette.expressive) FLEX_SEARCH_HEIGHT else OmniSizes.touchTarget)
                    .clip(OmniShapes.pill)
                    .background(palette.inner)
                    .drawBorder(OmniSizes.hairline, OmniShapes.pill) { borderColor.value }
                    .padding(start = if (palette.expressive) OmniSpacing.s12 else OmniSpacing.s16, end = OmniSpacing.s4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (palette.expressive) {
                    // Flex: the Omni mark (pill + dot) where Pixel's search has its logo.
                    OmniSearchMark(palette)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = palette.textSecondary,
                        modifier = Modifier.size(OmniSizes.icon),
                    )
                }
                Spacer(Modifier.width(OmniSpacing.s12))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = OmniSpacing.s12),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = OmniType.input.inBar,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
                AnimatedVisibility(
                    visible = value.isNotEmpty(),
                    enter = if (reduced) fadeIn(OmniMotion.reducedFade()) else scaleIn(OmniMotion.SpringPress) + fadeIn(),
                    exit = if (reduced) fadeOut(OmniMotion.reducedFade()) else scaleOut(OmniMotion.closeTween()) + fadeOut(OmniMotion.closeTween()),
                ) {
                    Box(
                        modifier = Modifier
                            .size(OmniSizes.touchTarget)
                            .pressable(enabled = interactive, onClickLabel = "Clear", onClick = onClear),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cancel,
                            contentDescription = "Clear",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(OmniSizes.icon),
                        )
                    }
                }
                // Empty field + text on the clipboard: Paste in place of the clear X.
                AnimatedVisibility(
                    visible = showPaste,
                    enter = if (reduced) fadeIn(OmniMotion.reducedFade()) else scaleIn(OmniMotion.SpringPress) + fadeIn(),
                    exit = if (reduced) fadeOut(OmniMotion.reducedFade()) else scaleOut(OmniMotion.closeTween()) + fadeOut(OmniMotion.closeTween()),
                ) {
                    PastePill(onClick = ::paste)
                }
                if (value.isEmpty() && !showPaste) Spacer(Modifier.width(OmniSpacing.s12))
            }
        },
    )
}

/** Small accent "Paste" pill inside the input (48dp touch target around a 32dp pill). */
@Composable
private fun PastePill(onClick: () -> Unit) {
    val colors = LocalBarPalette.current.action
    Box(
        modifier = Modifier
            .heightIn(min = OmniSizes.touchTarget)
            .pressable(onClickLabel = "Paste", onClick = onClick)
            .padding(start = OmniSpacing.s4, end = OmniSpacing.s4),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = OmniSizes.pastePillHeight)
                .clip(OmniShapes.pill)
                .background(colors.container)
                .then(
                    if (colors.border != null) Modifier.drawBorder(OmniSizes.hairline, OmniShapes.pill) { colors.border } else Modifier
                )
                .padding(horizontal = OmniSpacing.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.ContentPaste,
                contentDescription = null,
                tint = colors.icon,
                modifier = Modifier.size(OmniSizes.iconSmall),
            )
            Spacer(Modifier.width(OmniSpacing.s4))
            Text(text = "Paste", style = OmniType.toolbar.inBar, color = colors.label, maxLines = 1)
        }
    }
}

@Composable
private fun PreviewPill(preview: PreviewUi, onClick: (() -> Unit)?, onAction: (() -> Unit)? = null) {
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val slidePx = remember(density) { with(density) { OmniMotion.ContentSwapSlide.roundToPx() } }
    val palette = LocalBarPalette.current
    val big = preview.isBigResult(palette)
    val background = animateColorAsState(
        targetValue = when {
            // Flex: a math result stands on the card itself, big, like Pixel's calculator.
            big -> palette.inner.copy(alpha = 0f)
            preview.tone == PreviewTone.Success -> palette.successContainer
            preview.tone == PreviewTone.Warning -> palette.warningContainer
            preview.tone == PreviewTone.Danger -> palette.dangerContainer
            else -> palette.inner
        },
        animationSpec = OmniMotion.morphTween(),
        label = "previewBg",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = OmniSizes.touchTarget)
            .then(if (onClick != null) Modifier.pressable(onClick = onClick) else Modifier)
            .clip(OmniShapes.pill)
            .drawBackground(OmniShapes.pill) { background.value }
            .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
        contentAlignment = Alignment.CenterStart,
    ) {
        // Animate only when the content TYPE changes, never on each keystroke within a type.
        AnimatedContent(
            targetState = preview,
            contentKey = { it.kind },
            transitionSpec = {
                if (reduced) {
                    fadeIn(OmniMotion.reducedFade()) togetherWith fadeOut(OmniMotion.reducedFade())
                } else if (targetState.tone == PreviewTone.Success) {
                    (fadeIn(OmniMotion.morphTween()) + slideInVertically(OmniMotion.morphTween()) { slidePx })
                        .togetherWith(fadeOut(OmniMotion.morphTween()) + slideOutVertically(OmniMotion.morphTween()) { -slidePx })
                } else {
                    (fadeIn(OmniMotion.swapTween()) + slideInVertically(OmniMotion.swapTween()) { slidePx })
                        .togetherWith(fadeOut(OmniMotion.swapTween()) + slideOutVertically(OmniMotion.swapTween()) { -slidePx })
                }
            },
            label = "previewContent",
        ) { shown ->
            PreviewContent(shown, onAction)
        }
    }
}

@Composable
private fun PreviewContent(preview: PreviewUi, onAction: (() -> Unit)?) {
    val palette = LocalBarPalette.current
    val (iconColor: Color, textColor: Color) = when (preview.tone) {
        PreviewTone.Result -> palette.accent to palette.textPrimary
        PreviewTone.Hint -> palette.textSecondary to palette.textSecondary
        PreviewTone.Success -> palette.successContent to palette.successContent
        PreviewTone.Warning -> palette.warningContent to palette.warningContent
        PreviewTone.Danger -> palette.dangerContent to palette.dangerContent
        PreviewTone.Loading -> palette.accent to palette.textSecondary
    }
    // Glass: the math result in the Doto dot-matrix face; everything else stays Inter.
    val numbers = palette.numbers
    val textStyle = if (numbers != null && preview.kind == PreviewKind.Math) numbers else OmniType.previewResult.inBar
    val big = preview.isBigResult(palette)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (big) {
            BigResult(preview.text, textStyle, textColor, palette, Modifier.weight(1f))
        } else {
        Box(modifier = Modifier.size(OmniSizes.iconSmall), contentAlignment = Alignment.Center) {
            if (preview.tone == PreviewTone.Loading) {
                // Omni Expressive: a blob that morphs through soft shapes while it turns.
                MorphLoader(color = palette.accent, modifier = Modifier.size(OmniSizes.iconSmall))
            } else {
                val icon = @Composable {
                    Icon(
                        imageVector = preview.icon,
                        contentDescription = null,
                        tint = iconColor,
                        modifier = Modifier.size(OmniSizes.iconSmall),
                    )
                }
                // The success check springs in with a little spin.
                if (preview.tone == PreviewTone.Success) PopIn { icon() } else icon()
            }
        }
        Spacer(Modifier.width(OmniSpacing.s8))
        Text(
            text = preview.text,
            style = textStyle,
            color = textColor,
            // Warnings and errors wrap to a second line rather than cut off the advice.
            maxLines = if (preview.tone == PreviewTone.Warning || preview.tone == PreviewTone.Danger) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        }
        val actionLabel = preview.actionLabel
        if (actionLabel != null) {
            Spacer(Modifier.width(OmniSpacing.s8))
            // Small text button inside the pill (hard errors: Retry).
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .pressable(enabled = onAction != null, onClickLabel = actionLabel) { onAction?.invoke() }
                    .padding(horizontal = OmniSpacing.s4),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = actionLabel, style = OmniType.toolbar.inBar, color = palette.textPrimary, maxLines = 1)
            }
        }
        if (preview.showEnterHint) {
            Spacer(Modifier.width(OmniSpacing.s8))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardReturn,
                contentDescription = null,
                tint = palette.textSecondary,
                modifier = Modifier.size(OmniSizes.iconSmall),
            )
        }
    }
}

private const val RECENT_LABEL = "RECENT"

// ---- Flex "Pixel Search" layout ----

private val FLEX_SEARCH_HEIGHT = 56.dp
private val FLEX_MARK_SIZE = 32.dp
private val FLEX_RESULT_MAX = 34.sp
private val FLEX_RESULT_MIN = 18.sp
private val FLEX_TOOLBAR_GAP = 10.dp
private val FLEX_TOOLBAR_BUTTON = 48.dp
private val FLEX_TOOLBAR_ELEVATION = 8.dp
private val FLEX_TOOLBAR_DIVIDER_HEIGHT = 24.dp
private const val FLEX_MARK_PILL_WIDTH = 0.52f
private const val FLEX_MARK_PILL_HEIGHT = 0.22f
private const val FLEX_MARK_DOT = 0.11f

/** Flex: a math result is shown big, on the card itself. */
private fun PreviewUi.isBigResult(palette: BarPalette): Boolean =
    palette.expressive && kind == PreviewKind.Math && tone == PreviewTone.Result

/** "= 2,183.00 · GST 333.00": the number big (shrinking to fit), the GST line small under it. */
@Composable
private fun BigResult(text: String, style: TextStyle, color: Color, palette: BarPalette, modifier: Modifier) {
    val parts = text.split(" · ", limit = 2)
    Column(modifier = modifier) {
        BasicText(
            text = parts[0],
            style = style.copy(color = color, fontSize = FLEX_RESULT_MAX, lineHeight = FLEX_RESULT_MAX),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = FLEX_RESULT_MIN, maxFontSize = FLEX_RESULT_MAX),
        )
        if (parts.size > 1) {
            Text(text = parts[1], style = OmniType.rowCaption.inBar, color = palette.textSecondary, maxLines = 1)
        }
    }
}

/** The Omni mark in the Flex search pill: the app's pill-and-dot glyph on a tonal circle. */
@Composable
private fun OmniSearchMark(palette: BarPalette) {
    val container = palette.action.container
    val pill = palette.action.label
    Spacer(
        modifier = Modifier
            .size(FLEX_MARK_SIZE)
            .drawBehind {
                drawCircle(container)
                val w = size.width * FLEX_MARK_PILL_WIDTH
                val h = size.height * FLEX_MARK_PILL_HEIGHT
                val left = (size.width - w) / 2f
                val top = (size.height - h) / 2f
                drawRoundRect(pill, topLeft = Offset(left, top), size = Size(w, h), cornerRadius = CornerRadius(h / 2f))
                drawCircle(container, radius = size.width * FLEX_MARK_DOT / 2f, center = Offset(left + h / 2f, top + h / 2f))
            },
    )
}

/**
 * Flex: the toolbar lifted off the card into its own floating pill (Material 3 Expressive
 * floating toolbar): round icon buttons, a divider, then Close. Same actions as [BarToolbar];
 * the names are the buttons' TalkBack labels.
 */
@Composable
private fun FloatingBarToolbar(
    onBeam: (() -> Unit)?,
    onPull: (() -> Unit)?,
    laptopLocked: Boolean,
    laptopAsleep: Boolean,
    onLaptopLock: (() -> Unit)?,
    onRescan: (() -> Unit)?,
    onClose: (() -> Unit)?,
) {
    val palette = LocalBarPalette.current
    val main = listOf(
        ToolbarItem(Icons.Rounded.Laptop, "Beam", onBeam),
        ToolbarItem(Icons.Rounded.Download, "From PC", onPull),
        laptopLockItem(laptopLocked, laptopAsleep, onLaptopLock),
        ToolbarItem(Icons.Rounded.Refresh, "Re-scan", onRescan),
    )
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .shadow(FLEX_TOOLBAR_ELEVATION, OmniShapes.pill)
                .clip(OmniShapes.pill)
                .background(palette.cardColorOpaque)
                .padding(OmniSpacing.s4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            main.forEach { FloatingToolbarButton(it, emphasized = false) }
            Box(
                modifier = Modifier
                    .padding(horizontal = OmniSpacing.s4)
                    .size(width = OmniSizes.hairline, height = FLEX_TOOLBAR_DIVIDER_HEIGHT)
                    .background(palette.divider),
            )
            FloatingToolbarButton(ToolbarItem(Icons.Rounded.Close, "Close", onClose), emphasized = true)
        }
    }
}

@Composable
private fun FloatingToolbarButton(item: ToolbarItem, emphasized: Boolean) {
    val palette = LocalBarPalette.current
    val enabled = item.onClick != null
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fill by animateColorAsState(
        targetValue = when {
            emphasized -> palette.action.container
            pressed -> palette.inner
            else -> palette.inner.copy(alpha = 0f)
        },
        animationSpec = OmniMotion.swapTween(),
        label = "floatingButtonFill",
    )
    val tint by animateColorAsState(
        targetValue = when {
            !enabled -> palette.textTertiary
            emphasized -> palette.action.label
            else -> palette.textPrimary
        },
        animationSpec = OmniMotion.swapTween(),
        label = "floatingButtonTint",
    )
    Box(
        modifier = Modifier
            .size(FLEX_TOOLBAR_BUTTON)
            .pressable(enabled = enabled, onClickLabel = item.description, interactionSource = source) { item.onClick?.invoke() }
            .clip(OmniShapes.pill)
            .drawBehind { drawCircle(fill) },
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = item.icon, contentDescription = item.description, tint = tint, modifier = Modifier.size(OmniSizes.icon))
    }
}

/** "Recent" text toggle at the right of the chip row; accent while the history row is open. */
@Composable
private fun RecentChip(on: Boolean, onClick: (() -> Unit)?) {
    // Grey like the history chips while off, accent while the Recent row is open.
    val chip = remember(on) {
        ChipUi(
            key = RECENT_CHIP_KEY,
            label = "Recent",
            icon = Icons.Rounded.History,
            tint = if (on) OmniColors.accent else OmniColors.textSecondary,
        )
    }
    OmniChip(
        chip = chip,
        onClick = onClick,
        modifier = Modifier.semantics {
            role = Role.Switch
            stateDescription = if (on) "Shown" else "Hidden"
        },
    )
}

private const val RECENT_CHIP_KEY = "recent-toggle"

/**
 * A toolbar button. [widestLabel] is the longest text it ever shows (Lock / Unlock): the row
 * is fitted and the label sized for it, so nothing moves when the text changes. [description]
 * is what TalkBack says the tap does.
 */
private class ToolbarItem(
    val icon: ImageVector,
    val label: String,
    val onClick: (() -> Unit)?,
    val widestLabel: String = label,
    val description: String = label,
)

private const val LOCK_LABEL = "Lock"
private const val ASLEEP_LABEL = "Asleep"

/**
 * The laptop button: Unlock (locked), Asleep (no answer: tap waits up to 25 s for it to be
 * woken, then locks or unlocks), else Lock. Sized for its widest text so nothing moves.
 */
private fun laptopLockItem(locked: Boolean, asleep: Boolean, onClick: (() -> Unit)?): ToolbarItem = when {
    locked -> ToolbarItem(Icons.Rounded.LockOpen, UNLOCK_LABEL, onClick, UNLOCK_LABEL, "Unlock laptop")
    asleep -> ToolbarItem(Icons.Rounded.Bedtime, ASLEEP_LABEL, onClick, UNLOCK_LABEL, "Laptop is asleep: wake it, then tap")
    else -> ToolbarItem(Icons.Rounded.Lock, LOCK_LABEL, onClick, UNLOCK_LABEL, "Lock laptop")
}
private const val UNLOCK_LABEL = "Unlock"

/** Toolbar labels give way in this order (by item index) when the row is too narrow. */
private val TOOLBAR_LABEL_DROP_ORDER = intArrayOf(4, 3, 2, 0, 1) // Close, Re-scan, Lock, Beam, From PC

@Composable
private fun BarToolbar(
    onBeam: (() -> Unit)?,
    onPull: (() -> Unit)?,
    laptopLocked: Boolean,
    laptopAsleep: Boolean,
    onLaptopLock: (() -> Unit)?,
    onRescan: (() -> Unit)?,
    onClose: (() -> Unit)?,
) {
    val palette = LocalBarPalette.current
    val lockItem = laptopLockItem(laptopLocked, laptopAsleep, onLaptopLock)
    val items = listOf(
        ToolbarItem(Icons.Rounded.Laptop, "Beam", onBeam),
        ToolbarItem(Icons.Rounded.Download, "From PC", onPull),
        lockItem,
        ToolbarItem(Icons.Rounded.Refresh, "Re-scan", onRescan),
        ToolbarItem(Icons.Rounded.Close, "Close", onClose),
    )
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Label widths at the current font scale; only re-measured when that changes (the lock
    // button's text changes, its widest text doesn't).
    val widestLabels = items.map { it.widestLabel }
    val toolbarStyle = OmniType.toolbar.inBar
    val labelWidths = remember(measurer, density, widestLabels, toolbarStyle) {
        widestLabels.map { measurer.measure(it, toolbarStyle).size.width }
    }
    Column {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(OmniSizes.hairline)
                .background(palette.divider)
        )
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val labeled = remember(constraints.maxWidth, labelWidths) {
                with(density) {
                    labelsThatFit(
                        maxWidth = constraints.maxWidth,
                        labelWidths = labelWidths,
                        labeledBase = (OmniSpacing.s12 * 2 + OmniSizes.iconSmall + OmniSpacing.s4).roundToPx(),
                        iconOnly = OmniSizes.touchTarget.roundToPx(),
                        dropOrder = TOOLBAR_LABEL_DROP_ORDER,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = OmniSizes.toolbarHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { index, item ->
                    if (index == items.lastIndex) Spacer(Modifier.weight(1f))
                    ToolbarAction(
                        icon = item.icon,
                        label = item.label,
                        onClick = item.onClick,
                        showLabel = labeled[index],
                        description = item.description,
                        labelMinWidth = with(density) { labelWidths[index].toDp() },
                    )
                }
            }
        }
    }
}

/**
 * Which button labels fit in [maxWidth] px: labels are dropped in [dropOrder] (item
 * indexes) until the row fits, so nothing clips at large font sizes. [fixedWidth] is the
 * rest of the row (other content and gaps).
 */
internal fun labelsThatFit(
    maxWidth: Int,
    labelWidths: List<Int>,
    labeledBase: Int,
    iconOnly: Int,
    dropOrder: IntArray,
    fixedWidth: Int = 0,
): BooleanArray {
    val labeled = BooleanArray(labelWidths.size) { true }
    fun total() = fixedWidth + labelWidths.indices.sumOf { if (labeled[it]) labeledBase + labelWidths[it] else iconOnly }
    for (index in dropOrder) {
        if (total() <= maxWidth) break
        labeled[index] = false
    }
    return labeled
}

@Composable
private fun ToolbarAction(
    icon: ImageVector,
    label: String,
    onClick: (() -> Unit)?,
    showLabel: Boolean = true,
    description: String = label,
    labelMinWidth: Dp = 0.dp,
) {
    val enabled = onClick != null
    val palette = LocalBarPalette.current
    val color by animateColorAsState(
        targetValue = if (enabled) palette.textSecondary else palette.textTertiary,
        animationSpec = OmniMotion.swapTween(),
        label = "toolbarColor",
    )
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = OmniSizes.toolbarHeight)
            .pressable(enabled = enabled, onClickLabel = description) { onClick?.invoke() }
            .clip(OmniShapes.pill)
            .padding(horizontal = OmniSpacing.s12),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            // Icon-only (narrow row): the icon carries the label for TalkBack.
            contentDescription = if (showLabel) null else description,
            tint = color,
            modifier = Modifier.size(OmniSizes.iconSmall),
        )
        if (showLabel) {
            Spacer(Modifier.width(OmniSpacing.s4))
            Text(
                text = label,
                style = OmniType.toolbar.inBar,
                color = color,
                maxLines = 1,
                modifier = Modifier.widthIn(min = labelMinWidth),
            )
        }
    }
}

fun copyToClipboard(context: Context, value: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Omni-Bar", value))
}

/**
 * The clipboard's text, read at tap time from inside our focused overlay window (Android 10+
 * only allows reads while we have input focus; never from the background service).
 */
fun readClipboardText(context: Context): String? = try {
    val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
    if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(context)?.toString() else null
} catch (_: SecurityException) {
    null
}

/** Plain text, HTML, … (anything `coerceToText` turns into text without a resolver). */
private const val TEXT_MIME_TYPES = "text/*"

/**
 * Whether the clipboard holds text. Reads only the clip's description (its MIME types),
 * never the content, so it doesn't count as a paste (no "pasted from clipboard" notice).
 */
fun clipboardHasText(context: Context): Boolean = try {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard != null && clipboard.hasPrimaryClip() &&
        clipboard.primaryClipDescription?.hasMimeType(TEXT_MIME_TYPES) == true
} catch (_: SecurityException) {
    false
}
