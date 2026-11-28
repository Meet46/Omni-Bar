package io.github.meet46.omnibar

import io.github.meet46.omnibar.ui.theme.inBar

import android.graphics.BlurMaskFilter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.meet46.omnibar.ui.components.ChipUi
import io.github.meet46.omnibar.ui.components.OmniChip
import io.github.meet46.omnibar.ui.components.drawBorder
import io.github.meet46.omnibar.ui.components.pressable
import io.github.meet46.omnibar.ui.components.tick
import io.github.meet46.omnibar.ui.theme.LocalBarPalette
import io.github.meet46.omnibar.ui.theme.LocalReducedMotion
import io.github.meet46.omnibar.ui.theme.OmniColors
import io.github.meet46.omnibar.ui.theme.OmniMotion
import io.github.meet46.omnibar.ui.theme.OmniPick
import io.github.meet46.omnibar.ui.theme.OmniShapes
import io.github.meet46.omnibar.ui.theme.OmniSizes
import io.github.meet46.omnibar.ui.theme.OmniSpacing
import io.github.meet46.omnibar.ui.theme.OmniType
import kotlin.math.max
import kotlin.math.min

/** Success key of the pill's Copy button (its success morph, then the bar closes). */
object PickKeys {
    const val COPY = "pick:copy"
}

/** Pill button labels give way in this order when the pill is too narrow: Cancel, Beam, Copy. */
private val PILL_LABEL_DROP_ORDER = intArrayOf(2, 1, 0)

/** The part editor appears from this scale (like the text menu). */
private const val EDITOR_APPEAR_SCALE = 0.96f

/**
 * "Pick text", Live Text style: the bar is hidden, the screen is dimmed 25%, and the real
 * screen's text shows through soft rounded highlights cut out of the dim (the overlay
 * window's origin is the screen's top-left, so node bounds are window coordinates).
 * Sentences (4+ words or 20+ characters) are highlighted at rest; shorter text (names,
 * counts, labels) has no highlight but is still tappable and lights up when picked. Tap to
 * pick, long-press to choose part of a text; the bottom pill copies or beams the picks, or
 * cancels. Its List icon opens the Grab text list instead.
 */
@Composable
fun PickLayer(
    items: List<PickItem>,
    selection: Map<Int, String>,
    editing: Int?,
    /** Bar success key: the Copy button morphs to "Copied" and nothing else reacts. */
    successKey: String?,
    onToggle: (Int) -> Unit,
    onLongPress: (Int) -> Unit,
    onApplyPart: (Int, String) -> Unit,
    onCloseEditor: () -> Unit,
    onCopy: () -> Unit,
    onBeam: () -> Unit,
    onCancel: () -> Unit,
    onList: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val palette = LocalBarPalette.current
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val interactive = successKey == null

    // Highlight layout off the main thread; the layer (already fading in) draws once it's in.
    val layout by produceState<PickLayout?>(initialValue = null, items, density) {
        val padding = with(density) { OmniPick.highlightPadding.roundToPx() }
        val gap = with(density) { OmniPick.highlightGap.roundToPx() }
        value = withContext(Dispatchers.Default) {
            PickLayout(PickText.highlightRects(items, padding, gap), items.map { PickText.isProminent(it.text) })
        }
    }
    // Picked amount per item (0 → 1), read while drawing: a pick only redraws the canvas.
    val picked = remember(items) { items.map { Animatable(0f) } }
    LaunchedEffect(selection, picked) {
        val spec = if (reduced) OmniMotion.reducedFade<Float>() else OmniMotion.morphTween()
        picked.forEachIndexed { index, amount ->
            launch { amount.animateTo(if (index in selection) 1f else 0f, spec) }
        }
    }

    val scrim = OmniColors.bgBase.copy(alpha = OmniPick.SCRIM_ALPHA)
    val restFill = if (palette.glass) {
        OmniPick.blue.copy(alpha = OmniPick.FILL_GLASS_ALPHA)
    } else {
        OmniColors.textPrimary.copy(alpha = OmniPick.FILL_OBSIDIAN_ALPHA)
    }
    val pickedFill = OmniPick.blue.copy(alpha = OmniPick.FILL_SELECTED_ALPHA)
    val glowArgb = OmniPick.blue.copy(alpha = OmniPick.GLOW_ALPHA).toArgb()
    val glowPaint = remember(density) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            maskFilter = BlurMaskFilter(with(density) { OmniPick.glowRadius.toPx() }, BlurMaskFilter.Blur.NORMAL)
        }
    }
    val check = rememberVectorPainter(Icons.Rounded.Check)
    val slop = with(density) { OmniPick.tapSlop.toPx() }
    val currentInteractive by rememberUpdatedState(interactive && editing == null)
    val currentLayout by rememberUpdatedState(layout)

    Box(modifier = Modifier.fillMaxSize()) {
        // Every highlight, the dim and the badges: ONE canvas (one draw pass, no per-item
        // composables). Taps are hit-tested here against the highlight rectangles.
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = "Pick text: ${items.size} pieces of text, ${selection.size} picked. " +
                        "Use List for a list you can read item by item."
                }
                .pointerInput(items) {
                    detectTapGestures(
                        onTap = { offset ->
                            val rects = currentLayout?.rects ?: return@detectTapGestures
                            val index = PickText.itemAt(rects, offset.x, offset.y, slop)
                            if (index >= 0 && currentInteractive) {
                                haptics.tick()
                                onToggle(index)
                            }
                        },
                        onLongPress = { offset ->
                            val rects = currentLayout?.rects ?: return@detectTapGestures
                            val index = PickText.itemAt(rects, offset.x, offset.y, slop)
                            if (index >= 0 && currentInteractive) {
                                haptics.tick()
                                onLongPress(index)
                            }
                        },
                    )
                }
                // Offscreen, so the highlights can cut holes in the dim.
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
        ) {
            drawRect(scrim)
            val current = layout ?: return@Canvas
            val corner = CornerRadius(OmniPick.highlightCorner.toPx())
            val badge = OmniPick.badge.toPx()
            val badgeIcon = OmniPick.badgeIcon.toPx()
            for (index in items.indices) {
                val rect = current.rects[index]
                if (rect.width <= 0 || rect.height <= 0) continue
                val amount = picked[index].value
                val lit = if (current.prominent[index]) 1f else amount
                if (lit <= 0f) continue
                val topLeft = Offset(rect.left.toFloat(), rect.top.toFloat())
                val size = Size(rect.width.toFloat(), rect.height.toFloat())
                // The text under a highlight isn't dimmed.
                drawRoundRect(Color.Black.copy(alpha = lit), topLeft, size, corner, blendMode = BlendMode.DstOut)
                if (amount > 0f) {
                    glowPaint.color = glowArgb
                    glowPaint.alpha = (android.graphics.Color.alpha(glowArgb) * amount).toInt()
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawRoundRect(
                            rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(),
                            corner.x, corner.y, glowPaint,
                        )
                    }
                }
                val fill = if (current.prominent[index]) lerp(restFill, pickedFill, amount) else pickedFill.copy(alpha = pickedFill.alpha * amount)
                drawRoundRect(fill, topLeft, size, corner)
            }
            // Check badges on top, on each picked highlight's top-right corner (they grow in).
            for (index in items.indices) {
                val amount = picked[index].value
                if (amount <= 0f) continue
                val rect = current.rects[index]
                val center = Offset(rect.right.toFloat(), rect.top.toFloat())
                val radius = badge / 2f * amount
                drawCircle(OmniPick.blue, radius, center)
                val iconSize = badgeIcon * amount
                translate(center.x - iconSize / 2f, center.y - iconSize / 2f) {
                    with(check) { draw(Size(iconSize, iconSize), colorFilter = ColorFilter.tint(OmniPick.badgeCheck)) }
                }
            }
        }

        PickPill(
            count = selection.size,
            copied = successKey == PickKeys.COPY,
            interactive = interactive,
            onList = {
                haptics.tick()
                onList()
            },
            onCopy = onCopy,
            onBeam = {
                haptics.tick()
                onBeam()
            },
            onCancel = {
                haptics.tick()
                onCancel()
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = OmniSpacing.s16)
                .padding(bottom = OmniSpacing.s16),
        )

        val editingItem = editing?.let { items.getOrNull(it) }
        val editingRect = editing?.let { layout?.rects?.getOrNull(it) }
        if (editing != null && editingItem != null && editingRect != null) {
            // Taps outside the editor close it without changing anything.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(editing) { detectTapGestures { onCloseEditor() } },
            )
            key(editing) {
                PickEditor(
                    text = editingItem.text,
                    rect = editingRect,
                    onApply = { part ->
                        haptics.tick()
                        onApplyPart(editing, part)
                    },
                )
            }
        }
    }
}

/** Highlight rectangles and which items are highlighted at rest, worked out off the main thread. */
private class PickLayout(val rects: List<PickRect>, val prominent: List<Boolean>)
/**
 * Bottom pill: [List] then "Tap text to select" until something is selected, then
 * "Copy N · Beam", and Cancel. Opaque card tint like the text menu (readable over anything).
 */
@Composable
private fun PickPill(
    count: Int,
    copied: Boolean,
    interactive: Boolean,
    onList: () -> Unit,
    onCopy: () -> Unit,
    onBeam: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalBarPalette.current
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val shape = OmniShapes.pill

    // Slides up 16.dp into place on SpringOpen (fade only with reduced motion).
    val rise = remember { Animatable(if (reduced) 0f else 1f) }
    LaunchedEffect(Unit) { rise.animateTo(0f, OmniMotion.SpringOpen) }
    val risePx = with(density) { OmniSpacing.s16.toPx() }

    val copyLabel = "Copy $count"
    val copyChip = remember(copyLabel) {
        ChipUi(key = PickKeys.COPY, label = copyLabel, icon = Icons.Rounded.ContentCopy, tint = OmniColors.accent, successLabel = "Copied")
    }

    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.BottomCenter) {
        // Widths at the current font scale: Copy (widest count), Beam, Cancel.
        val chipStyle = OmniType.chip.inBar
        val toolbarStyle = OmniType.toolbar.inBar
        val labelWidths = remember(measurer, density, chipStyle, toolbarStyle) {
            listOf(
                measurer.measure("Copy 999", chipStyle),
                measurer.measure("Beam", toolbarStyle),
                measurer.measure("Cancel", toolbarStyle),
            ).map { it.size.width }
        }
        val labeled = remember(constraints.maxWidth, labelWidths) {
            with(density) {
                labelsThatFit(
                    maxWidth = constraints.maxWidth,
                    labelWidths = labelWidths,
                    labeledBase = (OmniSizes.icon + OmniSpacing.s8 + OmniSpacing.s12 * 2).roundToPx(),
                    iconOnly = OmniSizes.touchTarget.roundToPx(),
                    dropOrder = PILL_LABEL_DROP_ORDER,
                    // The List button and the pill's own padding.
                    fixedWidth = (OmniSizes.touchTarget + OmniSpacing.s8 * 2).roundToPx(),
                )
            }
        }
        Row(
            modifier = Modifier
                .graphicsLayer {
                    translationY = rise.value * risePx
                    alpha = 1f - rise.value.coerceIn(0f, 1f)
                }
                .widthIn(max = OmniSizes.barMaxWidth)
                .shadow(OmniSizes.textMenuElevation, shape)
                .clip(shape)
                .background(if (palette.glass) palette.cardColor else palette.cardColorOpaque)
                .drawBorder(OmniSizes.hairline, shape) { palette.innerBorder ?: palette.divider }
                .padding(horizontal = OmniSpacing.s8)
                .animateContentSize(if (reduced) snap() else OmniMotion.SpringLayout),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PillButton(icon = Icons.AutoMirrored.Rounded.List, label = "List", showLabel = false, enabled = interactive, onClick = onList)
            AnimatedContent(
                targetState = count > 0,
                transitionSpec = {
                    val spec = if (reduced) OmniMotion.reducedFade<Float>() else OmniMotion.swapTween()
                    fadeIn(spec) togetherWith fadeOut(spec)
                },
                label = "pickPillContent",
            ) { hasSelection ->
                if (hasSelection) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OmniChip(
                            chip = copyChip,
                            onClick = if (interactive) onCopy else null,
                            success = copied,
                            iconOnly = !labeled[0],
                        )
                        PillButton(icon = Icons.Rounded.Laptop, label = "Beam", showLabel = labeled[1], enabled = interactive, onClick = onBeam)
                    }
                } else {
                    Text(
                        text = "Tap text to select",
                        style = OmniType.toolbar.inBar,
                        color = palette.textSecondary,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = OmniSpacing.s8),
                    )
                }
            }
            PillButton(icon = Icons.Rounded.Close, label = "Cancel", showLabel = labeled[2], enabled = interactive, onClick = onCancel)
        }
    }
}

/** Icon + label text button (48.dp target); icon-only when the label doesn't fit. */
@Composable
private fun PillButton(icon: ImageVector, label: String, showLabel: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalBarPalette.current
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = OmniSizes.touchTarget)
            .pressable(enabled = enabled, onClickLabel = label) { onClick() }
            .padding(horizontal = if (showLabel) OmniSpacing.s12 else OmniSpacing.s4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = if (showLabel) null else label,
            tint = palette.textSecondary,
            modifier = Modifier.size(OmniSizes.icon),
        )
        if (showLabel) {
            Spacer(Modifier.width(OmniSpacing.s8))
            Text(text = label, style = OmniType.toolbar.inBar, color = palette.textPrimary, maxLines = 1)
        }
    }
}

/**
 * Long-press editor: the box's text with accent selection handles (all of it selected to
 * start); "Use selection" makes the chosen part this box's selected text. Placed above the
 * box (below it if there's no room), inside the screen.
 */
@Composable
private fun PickEditor(text: String, rect: PickRect, onApply: (String) -> Unit) {
    val palette = LocalBarPalette.current
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val maxTextHeight = LocalConfiguration.current.screenHeightDp.dp * OmniPick.EDITOR_MAX_SCREEN_FRACTION
    var value by remember(text) { mutableStateOf(TextFieldValue(text, TextRange(0, text.length))) }
    val focusRequester = remember { FocusRequester() }
    val useChip = remember {
        ChipUi(key = "pick:part", label = "Use selection", icon = Icons.Rounded.Check, tint = OmniColors.accent)
    }
    val appear = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) {
        appear.animateTo(1f, OmniMotion.SpringPress)
    }
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (_: IllegalStateException) {
        }
    }
    val shape = OmniShapes.card
    val gap = with(density) { OmniSpacing.s8.roundToPx() }
    val margin = with(density) { OmniSpacing.s16.roundToPx() }

    Column(
        modifier = Modifier
            .layout { measurable, constraints ->
                val width = min(constraints.maxWidth - margin * 2, OmniPick.editorMaxWidth.roundToPx()).coerceAtLeast(0)
                val card = measurable.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = constraints.maxHeight))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val x = (constraints.maxWidth - card.width) / 2
                    val above = rect.top - gap - card.height
                    val y = if (above >= margin) above else rect.bottom + gap
                    card.place(x, y.coerceIn(0, max(0, constraints.maxHeight - card.height - margin)))
                }
            }
            .graphicsLayer {
                val t = appear.value
                alpha = t.coerceIn(0f, 1f)
                val scale = EDITOR_APPEAR_SCALE + (1f - EDITOR_APPEAR_SCALE) * t
                scaleX = scale
                scaleY = scale
            }
            .shadow(OmniSizes.textMenuElevation, shape)
            .clip(shape)
            .background(if (palette.glass) palette.cardColor else palette.cardColorOpaque)
            .drawBorder(OmniSizes.hairline, shape) { palette.innerBorder ?: palette.divider }
            // Taps inside the card stay in the card (they don't close it).
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(OmniSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(OmniSpacing.s12),
    ) {
        BasicTextField(
            value = value,
            onValueChange = { changed -> value = changed.copy(text = text) },
            readOnly = true,
            textStyle = OmniType.body.inBar.copy(color = palette.textPrimary),
            cursorBrush = SolidColor(palette.accent),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxTextHeight)
                .focusRequester(focusRequester),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Drag the handles to choose text",
                style = OmniType.rowCaption.inBar,
                color = palette.textSecondary,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(OmniSpacing.s8))
            val selection = value.selection
            OmniChip(
                chip = useChip,
                onClick = if (!selection.collapsed) {
                    { onApply(text.substring(selection.min, selection.max)) }
                } else {
                    null
                },
            )
        }
    }
}
