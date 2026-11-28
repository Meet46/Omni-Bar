package io.github.meet46.omnibar.ui.components

import io.github.meet46.omnibar.ui.theme.DashText
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Path
import io.github.meet46.omnibar.ui.theme.LocalDashColors
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.expandHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import io.github.meet46.omnibar.ui.theme.LocalReducedMotion
import io.github.meet46.omnibar.ui.theme.LocalBarPalette
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import io.github.meet46.omnibar.ui.theme.OmniColors
import io.github.meet46.omnibar.ui.theme.OmniMotion
import io.github.meet46.omnibar.ui.theme.OmniShapes
import io.github.meet46.omnibar.ui.theme.OmniSizes
import io.github.meet46.omnibar.ui.theme.OmniSpacing
import io.github.meet46.omnibar.ui.theme.OmniType
import kotlinx.coroutines.delay
import kotlin.math.min

// ---------------------------------------------------------------------------------------------
// Haptics. One haptic per user action; callers pick exactly one.
// ---------------------------------------------------------------------------------------------

fun HapticFeedback.tick() = performHapticFeedback(HapticFeedbackType.SegmentTick)
fun HapticFeedback.confirm() = performHapticFeedback(HapticFeedbackType.Confirm)
fun HapticFeedback.reject() = performHapticFeedback(HapticFeedbackType.Reject)
fun HapticFeedback.toggle(on: Boolean) =
    performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)

// ---------------------------------------------------------------------------------------------
// Press feedback: scale to 0.96 on SpringPress instead of a ripple.
// ---------------------------------------------------------------------------------------------

fun Modifier.pressable(
    enabled: Boolean = true,
    role: Role? = Role.Button,
    onClickLabel: String? = null,
    onLongClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    /** Pass one to also read the pressed state (e.g. a button's corner squeeze). */
    interactionSource: MutableInteractionSource? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val ownSource = remember { MutableInteractionSource() }
    val interactionSource = interactionSource ?: ownSource
    val pressed by interactionSource.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !reduced) OmniMotion.PRESS_SCALE else 1f,
        animationSpec = OmniMotion.SpringPress,
        label = "pressScale",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(
            if (onLongClick != null) {
                Modifier.combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    onClickLabel = onClickLabel,
                    role = role,
                    onLongClickLabel = onLongClickLabel,
                    onLongClick = onLongClick,
                    onClick = onClick,
                )
            } else {
                Modifier.clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    onClickLabel = onClickLabel,
                    role = role,
                    onClick = onClick,
                )
            }
        )
}

// ---------------------------------------------------------------------------------------------
// Draw-phase color helpers: animated colors are read while drawing, so a color animation
// only redraws instead of recomposing every frame.
// ---------------------------------------------------------------------------------------------

/** Fills [shape] with [color], read in the draw phase. */
fun Modifier.drawBackground(shape: Shape, color: () -> Color): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    onDrawBehind { drawOutline(outline, color()) }
}

/** Inner [width] stroke along [shape] (like Modifier.border), color read in the draw phase. */
fun Modifier.drawBorder(width: Dp, shape: Shape, color: () -> Color): Modifier = drawWithCache {
    val strokePx = width.toPx()
    val inset = Size(
        (size.width - strokePx).coerceAtLeast(0f),
        (size.height - strokePx).coerceAtLeast(0f),
    )
    val outline = shape.createOutline(inset, layoutDirection, this)
    val stroke = Stroke(strokePx)
    onDrawWithContent {
        drawContent()
        translate(strokePx / 2f, strokePx / 2f) { drawOutline(outline, color(), style = stroke) }
    }
}

// ---------------------------------------------------------------------------------------------
// Dashboard building blocks
// ---------------------------------------------------------------------------------------------

/** Omni Expressive section label: title case, wallpaper primary, outside the card. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = DashText.sectionLabel,
        color = LocalDashColors.current.sectionLabel,
        modifier = modifier.padding(start = OmniSpacing.s20, bottom = OmniSpacing.s8),
    )
}

/**
 * Omni Expressive grouped list: a tonal card with 28.dp outer corners and no
 * border; [RowDivider]s split it into separate segments. Animated height.
 */
@Composable
fun GroupedCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val dash = LocalDashColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(OmniShapes.group)
            .background(dash.card)
            .animateContentSize(if (reduced) snap() else OmniMotion.SpringLayout),
        content = content,
    )
}

/**
 * Splits a [GroupedCard] into segments: a 3.dp gap in the page colour, and the segments on
 * either side get rounded 8.dp inner corners (drawn here, just outside the gap).
 */
@Composable
fun RowDivider() {
    val page = LocalDashColors.current.background
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(OmniSizes.segmentGap)
            .drawWithCache {
                val r = OmniSizes.segmentInnerCorner.toPx()
                val w = size.width
                val h = size.height
                val corners = Path().apply {
                    // Each corner: an r × r square minus the quarter circle of the rounded segment.
                    cornerFillet(0f, 0f, r, toRight = true, up = true)
                    cornerFillet(w, 0f, r, toRight = false, up = true)
                    cornerFillet(0f, h, r, toRight = true, up = false)
                    cornerFillet(w, h, r, toRight = false, up = false)
                }
                onDrawBehind {
                    drawRect(page)
                    drawPath(corners, page)
                }
            },
    )
}

/** Adds the outside of a rounded corner whose square corner point is ([x], [y]). */
private fun Path.cornerFillet(x: Float, y: Float, r: Float, toRight: Boolean, up: Boolean) {
    val sx = if (toRight) 1f else -1f
    val sy = if (up) -1f else 1f
    moveTo(x, y)
    lineTo(x, y + sy * r)
    // Quarter circle centred r in from both edges, from the side edge back to the gap edge.
    quadraticTo(x, y, x + sx * r, y)
    close()
}

/**
 * Omni Expressive icon tile: the icon on a soft shape that morphs (with a
 * quarter turn) when its colour changes: a sunny burst when ready, a soft square when it
 * needs setup, a cookie otherwise. Accent tiles use the wallpaper's primary container.
 */
@Composable
fun IconTile(icon: ImageVector, color: Color) {
    val dash = LocalDashColors.current
    val accent = color == OmniColors.accent
    val containerState = animateColorAsState(
        targetValue = if (accent) dash.primaryContainer else OmniColors.tint(color),
        animationSpec = OmniMotion.statusCrossfade(),
        label = "tileColor",
    )
    val content by animateColorAsState(
        targetValue = if (accent) dash.onPrimaryContainer else color,
        animationSpec = OmniMotion.statusCrossfade(),
        label = "tileIcon",
    )
    val morph = rememberShapeMorph(OmniPolygons.tileFor(color))
    Box(
        modifier = Modifier
            .size(OmniSizes.iconTile)
            .drawWithCache {
                val path = Path()
                onDrawBehind { with(morph) { drawShape(containerState.value, path) } }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(OmniSizes.iconInTile),
        )
    }
}

/** "Ready" (success) / "Set up" (warning) pill with a 250 ms color crossfade and a check scale-in. */
@Composable
fun StatusPill(
    ready: Boolean,
    readyText: String = "Ready",
    notReadyText: String = "Set up",
) {
    val reduced = LocalReducedMotion.current
    val colorState = animateColorAsState(
        targetValue = if (ready) DashText.success else DashText.warning,
        animationSpec = OmniMotion.statusCrossfade(),
        label = "statusColor",
    )
    val color by colorState
    Row(
        modifier = Modifier
            .drawBackground(OmniShapes.pill) { OmniColors.tint(colorState.value) }
            .padding(horizontal = OmniSpacing.s8, vertical = OmniSpacing.s4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(
            visible = ready,
            enter = if (reduced) {
                fadeIn(OmniMotion.reducedFade())
            } else {
                expandHorizontally(OmniMotion.SpringLayout) + scaleIn(OmniMotion.SpringOpen) + fadeIn()
            },
            exit = if (reduced) {
                fadeOut(OmniMotion.reducedFade())
            } else {
                shrinkHorizontally(OmniMotion.SpringLayout) + fadeOut()
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(OmniSizes.iconTiny),
                )
                Spacer(Modifier.width(OmniSpacing.s4))
            }
        }
        Text(
            text = if (ready) readyText else notReadyText,
            style = DashText.statusPill,
            color = color,
            maxLines = 1,
        )
    }
}

/**
 * Omni Expressive button shape: a full pill at rest whose corners squeeze to 14.dp while
 * pressed (springy), as Material 3 Expressive buttons do.
 */
@Composable
private fun squeezeShape(pressed: Boolean, height: Dp): Shape {
    val reduced = LocalReducedMotion.current
    val corner by animateDpAsState(
        targetValue = if (pressed && !reduced) OmniSizes.buttonPressedCorner else height / 2,
        animationSpec = OmniMotion.SpringPressDp,
        label = "buttonCorner",
    )
    return RoundedCornerShape(corner)
}

/** Full-width primary button: wallpaper primary, 56.dp, 17.sp SemiBold label, optional icon. */
@Composable
fun AccentPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = LocalDashColors.current.primary,
    contentColor: Color = LocalDashColors.current.onPrimary,
    icon: ImageVector? = null,
) {
    val container by animateColorAsState(containerColor, OmniMotion.statusCrossfade(), label = "buttonBg")
    val content by animateColorAsState(contentColor, OmniMotion.statusCrossfade(), label = "buttonFg")
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape = squeezeShape(pressed, OmniSizes.buttonHeight)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = OmniSizes.buttonHeight)
            .pressable(interactionSource = source, onClick = onClick)
            .clip(shape)
            .drawBackground(shape) { container }
            .padding(horizontal = OmniSpacing.s24, vertical = OmniSpacing.s12),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, tint = content, modifier = Modifier.size(OmniSizes.icon))
            Spacer(Modifier.width(OmniSpacing.s8))
        }
        Text(text = text, style = DashText.button, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Full-width tonal button: wallpaper secondary container, 52.dp, 15.sp SemiBold label, optional icon. */
@Composable
fun SecondaryPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val dash = LocalDashColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape = squeezeShape(pressed, OmniSizes.buttonTonalHeight)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = OmniSizes.buttonTonalHeight)
            .pressable(interactionSource = source, onClick = onClick)
            .clip(shape)
            .background(dash.secondaryContainer)
            .padding(horizontal = OmniSpacing.s20, vertical = OmniSpacing.s12),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = dash.onSecondaryContainer,
                modifier = Modifier.size(OmniSizes.iconSmall),
            )
            Spacer(Modifier.width(OmniSpacing.s8))
        }
        Text(
            text = text,
            style = DashText.buttonSecondary,
            color = dash.onSecondaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Dashboard text field: filled surfaceHigh, 12.dp corners, no
 * underline, label above in textSecondary, accent border when focused, warning when [error].
 */
@Composable
fun OmniTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    /** Supporting text shown under the field in warning (e.g. "Looks wrong"). */
    error: String? = null,
    placeholder: String? = null,
) {
    val dash = LocalDashColors.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4)) {
        Text(text = label, style = DashText.rowCaption, modifier = Modifier.padding(start = OmniSpacing.s4))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            isError = error != null,
            textStyle = DashText.input,
            shape = OmniShapes.field,
            placeholder = placeholder?.let { { Text(text = it, style = DashText.input, color = DashText.secondary) } },
            supportingText = error?.let { { Text(text = it, style = DashText.rowCaption, color = DashText.warning) } },
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Next),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = DashText.primary,
                unfocusedTextColor = DashText.primary,
                errorTextColor = DashText.primary,
                focusedContainerColor = dash.field,
                unfocusedContainerColor = dash.field,
                errorContainerColor = dash.field,
                cursorColor = dash.primary,
                errorCursorColor = dash.primary,
                focusedBorderColor = dash.primary,
                unfocusedBorderColor = OmniColors.clear,
                errorBorderColor = DashText.warning,
            ),
        )
    }
}

/** How much wider the segment thumb gets while it slides (a liquid stretch). */
private const val THUMB_STRETCH = 0.22f

/**
 * Omni Expressive segmented control: tonal track, a wallpaper-primary thumb that
 * slides on SpringPress and stretches while it travels.
 */
@Composable
fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalReducedMotion.current
    val dash = LocalDashColors.current
    val positionState = animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = if (reduced) snap() else OmniMotion.SpringPress,
        label = "segmentThumb",
    )
    val fraction = 1f / options.size.coerceAtLeast(1)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(OmniShapes.pill)
            .background(dash.field),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .graphicsLayer {
                    val position = positionState.value
                    translationX = position * size.width
                    scaleX = 1f + THUMB_STRETCH * min(kotlin.math.abs(selectedIndex - position), 1f)
                }
                .padding(OmniSpacing.s4)
                .clip(OmniShapes.pill)
                .background(dash.primary)
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                val textColor by animateColorAsState(
                    targetValue = if (selected) dash.onPrimary else DashText.secondary,
                    animationSpec = OmniMotion.statusCrossfade(),
                    label = "segmentText",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = OmniSizes.touchTarget)
                        .pressable(role = Role.Tab) { if (!selected) onSelect(index) }
                        .padding(horizontal = OmniSpacing.s12, vertical = OmniSpacing.s12),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = DashText.chip,
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Material 3 Switch, Omni Expressive: wallpaper-primary track when on with a
 * check in the thumb; tonal track with an outlined thumb when off.
 */
@Composable
fun OmniSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val dash = LocalDashColors.current
    Switch(
        checked = checked,
        onCheckedChange = null, // the whole row toggles (bigger target, one haptic)
        modifier = modifier,
        thumbContent = if (checked) {
            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
        } else {
            null
        },
        colors = SwitchDefaults.colors(
            checkedThumbColor = dash.switchOnThumb,
            checkedTrackColor = dash.switchOn,
            checkedBorderColor = dash.switchOn,
            checkedIconColor = dash.switchOn,
            uncheckedThumbColor = dash.switchOffThumb,
            uncheckedTrackColor = dash.field,
            uncheckedBorderColor = dash.switchOffBorder,
        ),
    )
}

// ---------------------------------------------------------------------------------------------
// Chips
// ---------------------------------------------------------------------------------------------

@Immutable
data class ChipUi(
    val key: String,
    val label: String,
    val icon: ImageVector,
    /** Background tint (at 14%) and default icon color. */
    val tint: Color,
    val iconTint: Color = tint,
    /** Label shown during the success morph (e.g. "Copied"). */
    val successLabel: String = "Done",
    /** Count shown after the label ("Grab text · 12"); Doto on Glass. */
    val count: String? = null,
)

/**
 * Pill chip. When [success] is true it morphs (180 ms) to the success tint with a check
 * icon and [ChipUi.successLabel].
 */
@Composable
fun OmniChip(
    chip: ChipUi,
    onClick: (() -> Unit)?,
    success: Boolean = false,
    /** Optional long-press (e.g. remove a history chip). */
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    /** Narrow rows: icon only, the label becomes the icon's content description. */
    iconOnly: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalReducedMotion.current
    val palette = LocalBarPalette.current
    val colors = remember(palette, chip.tint, chip.iconTint) { palette.chip(chip.tint, chip.iconTint) }
    val doneColors = palette.chipSuccess
    val background = animateColorAsState(
        targetValue = if (success) doneColors.container else colors.container,
        animationSpec = if (reduced) OmniMotion.reducedFade() else OmniMotion.morphTween(),
        label = "chipBg",
    )
    val border = colors.border
    val label = remember(chip.label, chip.count, palette) {
        val count = chip.count
        if (count == null) {
            AnnotatedString(chip.label)
        } else {
            buildAnnotatedString {
                append(chip.label)
                append(" · ")
                val numbers = palette.numbers
                if (numbers != null) {
                    withStyle(SpanStyle(fontFamily = numbers.fontFamily, fontWeight = numbers.fontWeight)) { append(count) }
                } else {
                    append(count)
                }
            }
        }
    }
    Row(
        modifier = modifier
            .then(if (onClick != null) Modifier.minimumInteractiveComponentSize() else Modifier)
            .then(
                if (onClick != null) {
                    Modifier.pressable(
                        enabled = !success,
                        onLongClickLabel = onLongClickLabel,
                        onLongClick = onLongClick,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                }
            )
            .heightIn(min = OmniSizes.chipHeight)
            .drawBackground(OmniShapes.chip) { background.value }
            .then(if (border != null) Modifier.border(OmniSizes.hairline, border, OmniShapes.chip) else Modifier)
            .padding(horizontal = OmniSpacing.s12, vertical = OmniSpacing.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(
            targetState = success,
            transitionSpec = {
                val spec = if (reduced) OmniMotion.reducedFade<Float>() else OmniMotion.morphTween()
                (fadeIn(spec) togetherWith fadeOut(spec)).using(
                    SizeTransform(clip = false) { _, _ ->
                        if (reduced) snap() else OmniMotion.morphTween()
                    }
                )
            },
            label = "chipContent",
        ) { done ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                val icon = @Composable {
                    Icon(
                        imageVector = if (done) Icons.Rounded.Check else chip.icon,
                        contentDescription = if (iconOnly) (if (done) chip.successLabel else chip.label) else null,
                        tint = if (done) doneColors.icon else colors.icon,
                        modifier = Modifier.size(OmniSizes.iconTiny),
                    )
                }
                // Omni Expressive: the done check springs in with a little spin.
                if (done) PopIn { icon() } else icon()
                if (!iconOnly) {
                    Spacer(Modifier.width(OmniSpacing.s8))
                    Text(
                        text = if (done) AnnotatedString(chip.successLabel) else label,
                        style = palette.type(OmniType.chip),
                        color = if (done) doneColors.label else colors.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Horizontally scrolling chip row with a 16.dp fade mask on whichever edge can scroll,
 * and a 30 ms stagger (max 8) on first appearance.
 */
@Composable
fun ChipRow(
    chips: List<ChipUi>,
    onChipClick: ((ChipUi) -> Unit)?,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    /** Also fade the left edge once scrolled. Off for the static dashboard preview. */
    fadeStartEdge: Boolean = true,
    userScrollEnabled: Boolean = true,
    /** Key of the chip currently showing its success morph. */
    successKey: String? = null,
    onChipLongClick: ((ChipUi) -> Unit)? = null,
    /** Extra last item that scrolls with the chips (the bar's "Recent" chip). */
    trailing: (@Composable () -> Unit)? = null,
) {
    val reduced = LocalReducedMotion.current
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = 0, initialFirstVisibleItemScrollOffset = 0)
    // A re-scan replaces the list: always start again at the first chip.
    LaunchedEffect(chips) { listState.scrollToItem(0) }
    val density = LocalDensity.current
    val fadePx = remember(density) { with(density) { OmniSizes.chipFadeEdge.toPx() } }
    val shownKeys = remember { HashSet<String>() }

    LazyRow(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (listState.canScrollForward) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(OmniColors.bgBase, OmniColors.bgBase.copy(alpha = 0f)),
                            startX = size.width - fadePx,
                            endX = size.width,
                        ),
                        topLeft = Offset(size.width - fadePx, 0f),
                        size = Size(fadePx, size.height),
                        blendMode = BlendMode.DstIn,
                    )
                }
                if (fadeStartEdge && listState.canScrollBackward) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(OmniColors.bgBase.copy(alpha = 0f), OmniColors.bgBase),
                            startX = 0f,
                            endX = fadePx,
                        ),
                        topLeft = Offset.Zero,
                        size = Size(fadePx, size.height),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
        horizontalArrangement = Arrangement.spacedBy(OmniSpacing.s8),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = contentPadding,
        userScrollEnabled = userScrollEnabled,
    ) {
        itemsIndexed(chips, key = { _, chip -> chip.key }) { index, chip ->
            StaggeredAppear(
                index = index,
                alreadyShown = !shownKeys.add(chip.key),
                modifier = Modifier.animateItem(
                    fadeInSpec = null, // the stagger handles appearance
                    placementSpec = if (reduced) null else OmniMotion.SpringOpenOffset,
                    fadeOutSpec = if (reduced) OmniMotion.reducedFade() else OmniMotion.closeTween(),
                ),
            ) {
                OmniChip(
                    chip = chip,
                    onClick = onChipClick?.let { click -> { click(chip) } },
                    success = chip.key == successKey,
                    onLongClick = onChipLongClick?.let { longClick -> { longClick(chip) } },
                    onLongClickLabel = if (onChipLongClick != null) "Remove" else null,
                )
            }
        }
        if (trailing != null) {
            item(key = TRAILING_ITEM_KEY) {
                Box(
                    modifier = Modifier.animateItem(
                        fadeInSpec = if (reduced) OmniMotion.reducedFade() else OmniMotion.swapTween(),
                        placementSpec = if (reduced) null else OmniMotion.SpringOpenOffset,
                        fadeOutSpec = if (reduced) OmniMotion.reducedFade() else OmniMotion.closeTween(),
                    ),
                ) {
                    trailing()
                }
            }
        }
    }
}

private const val TRAILING_ITEM_KEY = "chip-row:trailing"

/** Flex: chips start at this size as they pop in. */
private const val CHIP_POP_FROM = 0.82f

/** Width of the shimmer highlight band relative to the placeholder chip. */
private const val SHIMMER_BAND_FRACTION = 0.6f

/**
 * Two placeholder chips with a sweeping highlight, shown while the first scan runs.
 * Same height as a real chip row, so swapping to the results doesn't jump.
 */
@Composable
fun ShimmerChips(modifier: Modifier = Modifier) {
    val sweep = rememberShimmerSweep()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = OmniSizes.touchTarget)
            .clearAndSetSemantics { contentDescription = "Scanning screen" },
        horizontalArrangement = Arrangement.spacedBy(OmniSpacing.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OmniSizes.shimmerChipWidths.forEach { width ->
            Box(
                modifier = Modifier
                    .size(width = width, height = OmniSizes.chipHeight)
                    .clip(OmniShapes.chip)
                    .shimmer(sweep),
            )
        }
    }
}

/** One shared sweep (0 → 1, repeating) for every placeholder; null with reduced motion. */
@Composable
private fun rememberShimmerSweep(): State<Float>? {
    if (LocalReducedMotion.current) return null
    return rememberInfiniteTransition(label = "shimmer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(OmniMotion.SHIMMER_MS, easing = LinearEasing)),
        label = "shimmerSweep",
    )
}

/** Placeholder fill (shimmerBase) with a highlight band swept across it by [sweep]. */
@Composable
private fun Modifier.shimmer(sweep: State<Float>?): Modifier {
    val palette = LocalBarPalette.current
    val base = palette.shimmerBase
    val highlight = palette.shimmerHighlight
    return drawWithCache {
        val band = size.width * SHIMMER_BAND_FRACTION
        val clear = highlight.copy(alpha = 0f)
        onDrawBehind {
            drawRect(base)
            val p = sweep?.value ?: return@onDrawBehind
            val x = -band + p * (size.width + band)
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(clear, highlight, clear),
                    startX = x,
                    endX = x + band,
                ),
            )
        }
    }
}

@Composable
private fun StaggeredAppear(
    index: Int,
    alreadyShown: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val pop = LocalBarPalette.current.expressive
    val progress = remember { Animatable(if (alreadyShown) 1f else 0f) }
    val slidePx = with(LocalDensity.current) { OmniMotion.ChipSlide.toPx() }
    LaunchedEffect(Unit) {
        if (progress.value >= 1f) return@LaunchedEffect
        if (reduced) {
            progress.animateTo(1f, OmniMotion.reducedFade())
        } else {
            delay(min(index, OmniMotion.STAGGER_MAX) * OmniMotion.STAGGER_MS)
            progress.animateTo(1f, OmniMotion.SpringOpen)
        }
    }
    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value
            alpha = p.coerceIn(0f, 1f)
            translationX = if (reduced) 0f else (1f - p) * slidePx
            // Flex: the chips also pop in (their spring overshoots a touch past full size).
            if (pop && !reduced) {
                val s = CHIP_POP_FROM + (1f - CHIP_POP_FROM) * p
                scaleX = s
                scaleY = s
            }
        }
    ) {
        content()
    }
}
