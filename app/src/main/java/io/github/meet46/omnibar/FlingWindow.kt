package io.github.meet46.omnibar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Photo
import io.github.meet46.omnibar.ui.components.RowDivider
import io.github.meet46.omnibar.ui.components.confirm
import io.github.meet46.omnibar.ui.components.pressable
import io.github.meet46.omnibar.ui.components.tick
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlin.math.abs
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.meet46.omnibar.ui.components.IconTile
import io.github.meet46.omnibar.ui.components.MorphLoader
import io.github.meet46.omnibar.ui.components.OmniSwitch
import io.github.meet46.omnibar.ui.components.drawBorder
import io.github.meet46.omnibar.ui.components.reject
import io.github.meet46.omnibar.ui.components.toggle
import io.github.meet46.omnibar.ui.theme.DashText
import io.github.meet46.omnibar.ui.theme.LocalBarPalette
import io.github.meet46.omnibar.ui.theme.LocalReducedMotion
import io.github.meet46.omnibar.ui.theme.OmniBarTheme
import io.github.meet46.omnibar.ui.theme.OmniColors
import io.github.meet46.omnibar.ui.theme.OmniMotion
import io.github.meet46.omnibar.ui.theme.OmniShapes
import io.github.meet46.omnibar.ui.theme.OmniSizes
import io.github.meet46.omnibar.ui.theme.OmniSpacing
import io.github.meet46.omnibar.ui.theme.OmniType
import io.github.meet46.omnibar.ui.theme.ProvideBarPalette
import io.github.meet46.omnibar.ui.theme.rememberBarPalette

/** What the Fling chip shows. */
sealed interface FlingChip {
    /** Catching: asking the laptop what's in front. */
    data class Catching(val laptop: String) : FlingChip

    /** Just tossed: what goes where, while it's sent. */
    data class Sending(val what: String, val laptop: String) : FlingChip
    data class Done(val message: String) : FlingChip
    data class Failed(val message: String) : FlingChip
}

/**
 * Fling's chip: its own small overlay window at the top centre, below the status bar (like
 * Ghost Keyboard's pill). Not focusable; only the chip itself takes touches. Main thread.
 */
class FlingChipWindow(private val context: Context) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null
    private var owner: OverlayLifecycleOwner? = null
    private var chip by mutableStateOf<FlingChip?>(null)
    private var leaving by mutableStateOf(false)

    fun show(state: FlingChip) {
        chip = state
        if (root != null) return
        val wm = windowManager ?: return
        val lifecycle = OverlayLifecycleOwner().also { it.create() }
        val layout = FrameLayout(context)
        lifecycle.attachTo(layout)
        val style = PreferencesManager(context).barStyle
        layout.addView(
            ComposeView(context).apply {
                setContent {
                    OmniBarTheme {
                        ProvideBarPalette(rememberBarPalette(style)) {
                            chip?.let { FlingChipView(it, leaving) }
                        }
                    }
                }
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        val density = context.resources.displayMetrics.density
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = statusBarHeight(wm) + ((OmniSpacing.s8 - CHIP_SHADOW_ROOM).value * density).toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fitInsetsTypes = 0
            title = "Omni-Bar Fling"
        }
        try {
            wm.addView(layout, p)
            root = layout
            owner = lifecycle
        } catch (_: Exception) {
            lifecycle.destroy()
        }
    }

    /** Flies up off the screen (after Done) or fades (otherwise), then the window goes. */
    fun hide() {
        val layout = root ?: return
        root = null
        leaving = true
        val lifecycle = owner
        owner = null
        main.postDelayed({
            try {
                windowManager?.removeView(layout)
            } catch (_: Exception) {
            }
            lifecycle?.destroy()
        }, LEAVE_MS)
    }

    private fun statusBarHeight(wm: WindowManager): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())
                .top
        } else {
            0
        }

    companion object {
        /** Long enough for the fly-away (OmniMotion's close is shorter). */
        const val LEAVE_MS = 320L
    }
}

private val CHIP_SHADOW_ROOM = OmniSpacing.s12
private val CHIP_MAX_WIDTH = 340.dp
private const val FLY_AWAY_SCREENS = 3f

/**
 * Card-tone pill, hairline border, shadow (like Ghost Keyboard's pill). Drops in on SpringOpen
 * with the throw's Confirm haptic; Done flies up off the top (it went to the laptop), Failed
 * shakes in warning with Reject.
 */
@Composable
private fun FlingChipView(state: FlingChip, leaving: Boolean) {
    val palette = LocalBarPalette.current
    val reduced = LocalReducedMotion.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val shape = OmniShapes.pill
    val dropPx = with(density) { OmniSpacing.s8.toPx() }
    val heightPx = with(density) { OmniSizes.touchTarget.toPx() }

    val presence = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        // The toss already buzzed (FlingHaptics, at the flick); only a failure adds Reject below.
        presence.animateTo(1f, if (reduced) OmniMotion.reducedFade() else OmniMotion.SpringOpen)
    }
    val flyAway = state is FlingChip.Done
    val exit = remember { Animatable(0f) }
    LaunchedEffect(leaving) {
        if (leaving) exit.animateTo(1f, if (reduced) OmniMotion.reducedFade() else OmniMotion.closeTween())
    }
    LaunchedEffect(state is FlingChip.Failed) {
        if (state is FlingChip.Failed) haptics.reject()
    }

    Box(modifier = Modifier.padding(CHIP_SHADOW_ROOM)) {
        Row(
            modifier = Modifier
                .graphicsLayer {
                    val p = presence.value
                    val out = exit.value
                    alpha = (p.coerceIn(0f, 1f) * (1f - out)).coerceIn(0f, 1f)
                    translationY = when {
                        reduced -> 0f
                        flyAway -> (p - 1f) * dropPx - out * heightPx * FLY_AWAY_SCREENS
                        else -> (p - 1f) * dropPx
                    }
                }
                .widthIn(max = CHIP_MAX_WIDTH)
                .shadow(OmniSizes.textMenuElevation, shape)
                .clip(shape)
                .background(if (palette.glass) palette.cardColor else palette.cardColorOpaque)
                .drawBorder(OmniSizes.hairline, shape) { palette.innerBorder ?: palette.divider }
                .heightIn(min = OmniSizes.touchTarget)
                .padding(horizontal = OmniSpacing.s16),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (state) {
                is FlingChip.Sending, is FlingChip.Catching -> MorphLoader(color = palette.accent, modifier = Modifier.size(OmniSizes.icon))
                is FlingChip.Done -> Icon(Icons.Rounded.CheckCircle, null, tint = OmniColors.success, modifier = Modifier.size(OmniSizes.icon))
                is FlingChip.Failed -> Icon(Icons.Rounded.Warning, null, tint = OmniColors.warning, modifier = Modifier.size(OmniSizes.icon))
            }
            Spacer(Modifier.width(OmniSpacing.s8))
            val text = when (state) {
                is FlingChip.Sending -> "${state.what} → ${state.laptop}"
                is FlingChip.Catching -> "Catching from ${state.laptop}…"
                is FlingChip.Done -> state.message
                is FlingChip.Failed -> state.message
            }
            Text(
                text = text,
                style = OmniType.toolbar,
                color = if (state is FlingChip.Failed) OmniColors.warning else palette.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

/**
 * The toss made visible: the screen as it was (the screenshot) lifts off as a card and is
 * thrown off the top of the phone, curving the way the wrist spun, while it goes to the laptop.
 * A full-screen overlay that takes no touches; it removes itself when the card is gone.
 */
class FlingThrowWindow(
    /** The accessibility service (its window manager can add accessibility overlays). */
    private val context: Context,
) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var root: FrameLayout? = null
    private var owner: OverlayLifecycleOwner? = null

    /** Plays the throw with [screen] (left open by the caller until [onFlown]). Main thread. */
    fun play(screen: Bitmap, curve: Float, onFlown: () -> Unit) {
        val wm = windowManager ?: return onFlown()
        val lifecycle = OverlayLifecycleOwner().also { it.create() }
        val layout = FrameLayout(context)
        lifecycle.attachTo(layout)
        val image = screen.asImageBitmap()
        layout.addView(
            ComposeView(context).apply {
                setContent {
                    OmniBarTheme { ThrowCard(image, curve, onFlown) }
                }
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        // Exactly the screen the screenshot shows, status bar and cutout included.
        val bounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) wm.maximumWindowMetrics.bounds else null
        val p = WindowManager.LayoutParams(
            bounds?.width() ?: WindowManager.LayoutParams.MATCH_PARENT,
            bounds?.height() ?: WindowManager.LayoutParams.MATCH_PARENT,
            // An accessibility overlay (the service's own window): Android caps app overlays
            // that let touches through at 80 % opacity, which drew the card see-through.
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fitInsetsTypes = 0
            title = "Omni-Bar Fling throw"
        }
        HighRefreshRate.request(p, context)
        try {
            wm.addView(layout, p)
            root = layout
            owner = lifecycle
        } catch (_: Exception) {
            lifecycle.destroy()
            onFlown()
        }
    }

    fun remove() {
        val layout = root ?: return
        root = null
        try {
            windowManager?.removeView(layout)
        } catch (_: Exception) {
        }
        owner?.destroy()
        owner = null
    }

    companion object {
        /** The whole throw. */
        const val THROW_MS = 420
    }
}

/**
 * Catch made visible: the laptop's window (a small picture of it) falls in from above as a card,
 * lands in the middle of the phone with a little bounce, and when [land] says so, dissolves into
 * the app that opens. A full-screen accessibility overlay that takes no touches.
 */
class FlingLandWindow(private val context: Context) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var root: FrameLayout? = null
    private var owner: OverlayLifecycleOwner? = null
    private var leaving by mutableStateOf(false)

    /** Drops [picture] in; [onLanded] once it sits on the phone. Main thread. */
    fun play(picture: Bitmap, onLanded: () -> Unit) {
        val wm = windowManager ?: return onLanded()
        val lifecycle = OverlayLifecycleOwner().also { it.create() }
        val layout = FrameLayout(context)
        lifecycle.attachTo(layout)
        val image = picture.asImageBitmap()
        layout.addView(
            ComposeView(context).apply {
                setContent { OmniBarTheme { LandCard(image, leaving, onLanded) } }
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        val bounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) wm.maximumWindowMetrics.bounds else null
        val p = WindowManager.LayoutParams(
            bounds?.width() ?: WindowManager.LayoutParams.MATCH_PARENT,
            bounds?.height() ?: WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fitInsetsTypes = 0
            title = "Omni-Bar Fling catch"
        }
        HighRefreshRate.request(p, context)
        try {
            wm.addView(layout, p)
            root = layout
            owner = lifecycle
        } catch (_: Exception) {
            lifecycle.destroy()
            onLanded()
        }
    }

    /** The card dissolves (into the app opening below it), then the window goes. */
    fun land() {
        if (root == null) return
        leaving = true
        Handler(Looper.getMainLooper()).postDelayed({ remove() }, LAND_OUT_MS.toLong() + LAND_OUT_SLACK_MS)
    }

    fun remove() {
        val layout = root ?: return
        root = null
        try {
            windowManager?.removeView(layout)
        } catch (_: Exception) {
        }
        owner?.destroy()
        owner = null
    }

    companion object {
        const val LAND_IN_MS = 460
        const val LAND_OUT_MS = 260
        const val LAND_OUT_SLACK_MS = 60L
    }
}

/** The card lands at this share of the phone's width (portrait), or height (landscape pictures). */
private const val LAND_WIDTH = 0.88f
private const val LAND_FROM_SCALE = 0.3f
private const val LAND_FROM_TILT = -10f
private const val LAND_OUT_SCALE = 1.08f
/** Falls fast, settles with a small overshoot (a catch). */
private val LandEasing = CubicBezierEasing(0.2f, 1.2f, 0.4f, 1f)

@Composable
private fun LandCard(image: ImageBitmap, leaving: Boolean, onLanded: () -> Unit) {
    val reduced = LocalReducedMotion.current
    val haptics = LocalHapticFeedback.current
    val fall = remember { Animatable(0f) }
    val out = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        fall.animateTo(1f, if (reduced) tween(OmniMotion.CLOSE_MS) else tween(FlingLandWindow.LAND_IN_MS, easing = LandEasing))
        // The catch: a light tick as it lands (the flick had its own buzz).
        haptics.tick()
        onLanded()
    }
    LaunchedEffect(leaving) {
        if (leaving) out.animateTo(1f, tween(FlingLandWindow.LAND_OUT_MS))
    }
    val density = LocalDensity.current
    val corner = with(density) { CARD_CORNER.toPx() }
    val shadow = with(density) { CARD_SHADOW.toPx() }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = SCRIM_ALPHA * fall.value.coerceIn(0f, 1f) * (1f - out.value) }
                .background(Color.Black),
        )
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth(LAND_WIDTH)
                .graphicsLayer {
                    val p = fall.value
                    val o = out.value
                    if (reduced) {
                        alpha = p.coerceIn(0f, 1f) * (1f - o)
                        return@graphicsLayer
                    }
                    val scale = (LAND_FROM_SCALE + (1f - LAND_FROM_SCALE) * p) * (1f + (LAND_OUT_SCALE - 1f) * o)
                    scaleX = scale
                    scaleY = scale
                    translationY = -(1f - p) * size.height * 2.2f
                    rotationZ = LAND_FROM_TILT * (1f - p)
                    alpha = (p * 3f).coerceIn(0f, 1f) * (1f - o)
                    shape = RoundedCornerShape(corner / scale.coerceAtLeast(0.3f) * 0.6f)
                    clip = true
                    shadowElevation = shadow
                },
        )
    }
}

/** Lift (the first part): the card shrinks a little and its corners round. */
private const val LIFT_END = 0.22f
private const val LIFT_SCALE = 0.9f
/** Then it flies: to this size, past the top edge, this far sideways at full curve, tilting. */
private const val FLY_SCALE = 0.22f
private const val FLY_UP_SCREENS = 1.1f
private const val FLY_SIDE_SCREENS = 0.5f
private const val FLY_TILT_DEGREES = 16f
/** Fades out over the last part. */
private const val FADE_FROM = 0.7f
private const val SCRIM_ALPHA = 0.3f
private val CARD_CORNER = 32.dp
private val CARD_SHADOW = 24.dp
/** Slow lift, then accelerating away (a throw speeds up as it leaves the hand). */
private val ThrowEasing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.4f)

@Composable
private fun ThrowCard(image: ImageBitmap, curve: Float, onFlown: () -> Unit) {
    val reduced = LocalReducedMotion.current
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(
            1f,
            if (reduced) tween(OmniMotion.CLOSE_MS) else tween(FlingThrowWindow.THROW_MS, easing = ThrowEasing),
        )
        onFlown()
    }
    val density = LocalDensity.current
    val corner = with(density) { CARD_CORNER.toPx() }
    val shadow = with(density) { CARD_SHADOW.toPx() }
    Box(modifier = Modifier.fillMaxSize()) {
        // A brief dim behind the card, so it reads as leaving the screen.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress.value
                    alpha = if (reduced) 0f else SCRIM_ALPHA * (1f - abs(2f * p - 1f))
                }
                .background(Color.Black),
        )
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress.value
                    if (reduced) {
                        alpha = 1f - p
                        return@graphicsLayer
                    }
                    val lift = (p / LIFT_END).coerceAtMost(1f)
                    val fly = ((p - LIFT_END) / (1f - LIFT_END)).coerceIn(0f, 1f)
                    val scale = (1f - (1f - LIFT_SCALE) * lift) * (1f - (1f - FLY_SCALE) * fly)
                    scaleX = scale
                    scaleY = scale
                    translationY = -fly * size.height * FLY_UP_SCREENS
                    translationX = curve * fly * fly * size.width * FLY_SIDE_SCREENS
                    rotationZ = curve * FLY_TILT_DEGREES * fly
                    alpha = 1f - ((p - FADE_FROM) / (1f - FADE_FROM)).coerceIn(0f, 1f)
                    shape = RoundedCornerShape(corner * lift / scale.coerceAtLeast(0.2f))
                    clip = true
                    shadowElevation = shadow * lift
                },
        )
    }
}

/** Dashboard row: "Fling" with its switch. Off: the motion sensor isn't used at all. */
@Composable
fun FlingSettingRow() {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var enabled by remember { mutableStateOf(Fling.isEnabled(context)) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = enabled,
                interactionSource = null,
                indication = null,
                role = Role.Switch,
            ) { on ->
                haptics.toggle(on)
                Fling.setEnabled(context, on)
                enabled = on
            }
            .heightIn(min = OmniSizes.touchTarget)
            .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon = Icons.Rounded.Laptop, color = OmniColors.accent)
        Spacer(Modifier.width(OmniSpacing.s8))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4)) {
            Text(text = "Toss to laptop", style = DashText.rowTitle)
            Text(
                text = if (enabled) {
                    "Flick your wrist toward the laptop to send: the YouTube video (same second), page, Maps place, photo or screen opens there. Flick toward yourself to bring what's on the laptop here."
                } else {
                    "Off: the motion sensor isn't used."
                },
                style = DashText.rowCaption,
            )
        }
        Spacer(Modifier.width(OmniSpacing.s12))
        OmniSwitch(checked = enabled)
    }
    if (enabled) {
        RowDivider()
        FlingPhotosRow()
    }
}

/**
 * Dashboard row: original photos from Google Photos. Without photo access a toss there sends a
 * picture of the screen; with it, the photo's own file, full quality. Tapping asks for access.
 */
@Composable
private fun FlingPhotosRow() {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var access by remember { mutableStateOf(FlingPhotos.access(context)) }
    val granted = access == FlingPhotos.Access.ALL
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = FlingPhotos.access(context)
        if (access == FlingPhotos.Access.ALL) haptics.confirm() else haptics.reject()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(enabled = !granted, onClickLabel = "Allow photo access") {
                haptics.tick()
                ask.launch(FlingPhotos.permissions)
            }
            .heightIn(min = OmniSizes.touchTarget)
            .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon = Icons.Rounded.Photo, color = if (granted) OmniColors.success else OmniColors.warning)
        // "Select photos" only lets Omni-Bar see the photos picked then: originals need "Allow all".
        Spacer(Modifier.width(OmniSpacing.s8))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4)) {
            Text(text = "Original photos", style = DashText.rowTitle)
            Text(
                text = when (access) {
                    FlingPhotos.Access.ALL ->
                        "On: a photo tossed from Google Photos goes as its own file, full quality and size, with its name."
                    FlingPhotos.Access.SELECTED ->
                        "Only selected photos: the others go as a picture of the screen. Tap, then choose “Allow all”."
                    FlingPhotos.Access.NONE ->
                        "Tap to allow photo access (choose “Allow all”): then Google Photos tosses send the original file."
                },
                style = DashText.rowCaption,
            )
        }
        if (!granted) {
            Spacer(Modifier.width(OmniSpacing.s12))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = DashText.secondary,
                modifier = Modifier.size(OmniSizes.icon),
            )
        }
    }
}
