package io.github.meet46.omnibar

import io.github.meet46.omnibar.ui.theme.inBar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import io.github.meet46.omnibar.ui.components.drawBackground
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.meet46.omnibar.ui.components.ChipUi
import io.github.meet46.omnibar.ui.components.OmniChip
import io.github.meet46.omnibar.ui.components.pressable
import io.github.meet46.omnibar.ui.theme.LocalReducedMotion
import io.github.meet46.omnibar.ui.theme.LocalBarPalette
import androidx.compose.ui.graphics.Color
import io.github.meet46.omnibar.ui.theme.OmniColors
import io.github.meet46.omnibar.ui.theme.OmniGrab
import io.github.meet46.omnibar.ui.theme.OmniMotion
import io.github.meet46.omnibar.ui.theme.OmniShapes
import io.github.meet46.omnibar.ui.theme.OmniSizes
import io.github.meet46.omnibar.ui.theme.OmniSpacing
import io.github.meet46.omnibar.ui.theme.OmniType

/** Success keys used by the Grab-text panel (distinct from chip ids). */
object GrabKeys {
    const val COPY_ALL = "grab:all"
    fun block(block: TextBlock) = "grab:block:${block.text}"
    fun selection(block: TextBlock) = "grab:sel:${block.text}"
}

/** Header labels give way in this order (Beam, Copy all) when the row is too narrow. */
private val GRAB_HEADER_DROP_ORDER = intArrayOf(0, 1)

private fun highlight(text: String, query: String, accent: Color): AnnotatedString {
    val ranges = TextBlocks.matchRanges(text, query)
    if (ranges.isEmpty()) return AnnotatedString(text)
    val style = SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)
    return buildAnnotatedString {
        append(text)
        ranges.forEach { addStyle(style, it.first, it.last + 1) }
    }
}

/**
 * "Grab text · N" pill shown above the chip row whenever blocks exist ("Grab text" without
 * a count while a web page is still loading its text).
 */
@Composable
fun GrabTextButton(count: Int, onClick: (() -> Unit)?) {
    val chip = remember(count) {
        ChipUi(
            key = "grab-button",
            label = "Grab text",
            icon = Icons.Rounded.TextFields,
            tint = OmniColors.accent,
            count = if (count > 0) count.toString() else null,
        )
    }
    OmniChip(chip = chip, onClick = onClick)
}

/**
 * Expanded "Grab text" panel: header (‹ Back, Beam, Copy all) + filtered block list,
 * capped at 60% of the screen height.
 */
@Composable
fun GrabPanel(
    blocks: List<TextBlock>,
    /** Timestamps and 1–2 character words, collapsed under "Show N more" at the end. */
    demoted: List<TextBlock>,
    showDemoted: Boolean,
    onToggleDemoted: () -> Unit,
    query: String,
    successKey: String?,
    selectingKey: String?,
    interactive: Boolean,
    onBack: () -> Unit,
    onCopyAll: () -> Unit,
    onBlockTap: (TextBlock) -> Unit,
    onBlockLongPress: (TextBlock) -> Unit,
    onCopySelection: (TextBlock, String) -> Unit,
    /** Beams the block in selection mode, or every visible block. */
    onBeam: () -> Unit,
    /** A beam is in flight: the Beam button is disabled (progress shows in the preview pill). */
    beaming: Boolean,
) {
    val reduced = LocalReducedMotion.current
    val palette = LocalBarPalette.current
    val maxListHeight = LocalConfiguration.current.screenHeightDp.dp * OmniGrab.LIST_MAX_SCREEN_FRACTION
    val beamChip = remember { ChipUi(key = "grab:beam", label = "Beam", icon = Icons.Rounded.Laptop, tint = OmniColors.accent) }
    val copyAllChip = remember {
        ChipUi(
            key = GrabKeys.COPY_ALL,
            label = "Copy all",
            icon = Icons.Rounded.ContentCopy,
            tint = OmniColors.accent,
            successLabel = "Copied",
        )
    }
    val hasBlocks = blocks.isNotEmpty() || demoted.isNotEmpty()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Label widths at the current font scale (and the bar's font): Back, Beam, Copy all.
    val toolbarStyle = OmniType.toolbar.inBar
    val chipStyle = OmniType.chip.inBar
    val labelWidths = remember(measurer, density, toolbarStyle, chipStyle) {
        listOf(
            measurer.measure("Back", toolbarStyle),
            measurer.measure(beamChip.label, chipStyle),
            measurer.measure(copyAllChip.label, chipStyle),
        ).map { it.size.width }
    }

    Column(verticalArrangement = Arrangement.spacedBy(OmniSpacing.s8)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Drop chip labels (Beam first) until Back + the chips fit on one line.
            // labeled[0] Beam, [1] Copy all.
            val labeled = remember(constraints.maxWidth, labelWidths) {
                with(density) {
                    val back = maxOf(
                        OmniSizes.touchTarget.roundToPx(),
                        (OmniSizes.icon + OmniSpacing.s12).roundToPx() + labelWidths[0],
                    )
                    val chips = labelWidths.subList(1, 3)
                    labelsThatFit(
                        maxWidth = constraints.maxWidth,
                        labelWidths = chips,
                        labeledBase = (OmniSpacing.s12 * 2 + OmniSizes.iconTiny + OmniSpacing.s8).roundToPx(),
                        iconOnly = OmniSizes.touchTarget.roundToPx(),
                        dropOrder = GRAB_HEADER_DROP_ORDER,
                        fixedWidth = back + OmniSpacing.s8.roundToPx() * (chips.size - 1),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .pressable(enabled = interactive, onClickLabel = "Back") { onBack() }
                        .padding(end = OmniSpacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = null,
                        tint = palette.textSecondary,
                        modifier = Modifier.size(OmniSizes.icon),
                    )
                    Text(text = "Back", style = OmniType.toolbar.inBar, color = palette.textSecondary, maxLines = 1)
                }
                Spacer(Modifier.weight(1f))
                AnimatedVisibility(
                    visible = hasBlocks,
                    enter = fadeIn(if (reduced) OmniMotion.reducedFade() else OmniMotion.swapTween()),
                    exit = fadeOut(if (reduced) OmniMotion.reducedFade() else OmniMotion.swapTween()),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(OmniSpacing.s8),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OmniChip(
                            chip = beamChip,
                            onClick = if (interactive && !beaming) onBeam else null,
                            iconOnly = !labeled[0],
                        )
                        OmniChip(
                            chip = copyAllChip,
                            onClick = if (interactive) onCopyAll else null,
                            success = successKey == GrabKeys.COPY_ALL,
                            iconOnly = !labeled[1],
                        )
                    }
                }
            }
        }

        if (!hasBlocks) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = OmniSpacing.s16),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SearchOff,
                    contentDescription = null,
                    tint = palette.textSecondary,
                    modifier = Modifier.size(OmniSizes.iconSmall),
                )
                Spacer(Modifier.width(OmniSpacing.s8))
                Text(
                    text = "No text matching '${query.trim()}'",
                    style = OmniType.rowCaption.inBar,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxListHeight),
                verticalArrangement = Arrangement.spacedBy(OmniSpacing.s8),
            ) {
                // Block texts are unique across both lists, so they key both.
                val shown = if (showDemoted) blocks + demoted else blocks
                items(shown, key = { it.text }) { block ->
                    BlockCard(
                        block = block,
                        query = query,
                        success = successKey == GrabKeys.block(block) || successKey == GrabKeys.selection(block),
                        selecting = selectingKey == block.text,
                        interactive = interactive && successKey == null,
                        onTap = { onBlockTap(block) },
                        onLongPress = { onBlockLongPress(block) },
                        onCopySelection = { selected -> onCopySelection(block, selected) },
                        modifier = Modifier.animateItem(
                            fadeInSpec = if (reduced) OmniMotion.reducedFade() else OmniMotion.swapTween(),
                            placementSpec = if (reduced) null else OmniMotion.SpringOpenOffset,
                            fadeOutSpec = if (reduced) OmniMotion.reducedFade() else OmniMotion.closeTween(),
                        ),
                    )
                }
                if (demoted.isNotEmpty()) {
                    // Last row: expanding inserts the demoted blocks above it.
                    item(key = DEMOTED_TOGGLE_KEY) {
                        DemotedToggle(
                            count = demoted.size,
                            expanded = showDemoted,
                            interactive = interactive,
                            onClick = onToggleDemoted,
                            modifier = Modifier.animateItem(
                                fadeInSpec = if (reduced) OmniMotion.reducedFade() else OmniMotion.swapTween(),
                                placementSpec = if (reduced) null else OmniMotion.SpringOpenOffset,
                                fadeOutSpec = if (reduced) OmniMotion.reducedFade() else OmniMotion.closeTween(),
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** Lazy key of the "Show N more" row (a NUL can't occur in a block's text). */
private const val DEMOTED_TOGGLE_KEY = "\u0000grab:demoted"

/** "Show N more" / "Show less": expands the demoted blocks (timestamps, tiny words). */
@Composable
private fun DemotedToggle(
    count: Int,
    expanded: Boolean,
    interactive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalBarPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .pressable(
                enabled = interactive,
                onClickLabel = if (expanded) "Hide timestamps and short words" else "Show timestamps and short words",
            ) { onClick() }
            .padding(horizontal = OmniSpacing.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (expanded) "Show less" else "Show $count more",
            style = OmniType.rowCaption.inBar.copy(fontWeight = FontWeight.SemiBold),
            color = palette.accent,
            maxLines = 1,
        )
        Spacer(Modifier.width(OmniSpacing.s4))
        Icon(
            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(OmniSizes.iconTiny),
        )
    }
}

@Composable
private fun BlockCard(
    block: TextBlock,
    query: String,
    success: Boolean,
    selecting: Boolean,
    interactive: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onCopySelection: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalReducedMotion.current
    val palette = LocalBarPalette.current
    var expanded by remember(block.text) { mutableStateOf(false) }
    var overflows by remember(block.text) { mutableStateOf(false) }
    val background = animateColorAsState(
        targetValue = if (success) palette.successContainer else palette.inner,
        animationSpec = if (reduced) OmniMotion.reducedFade() else OmniMotion.morphTween(),
        label = "blockBg",
    )
    val annotated = remember(block.text, query, palette) { highlight(block.text, query, palette.accent) }

    // Lazy-list item: no animateContentSize here (the list's animateItem moves neighbours).
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (interactive && !selecting) {
                    Modifier.pressable(
                        onClickLabel = "Copy",
                        onLongClickLabel = "Select text",
                        onLongClick = onLongPress,
                        onClick = onTap,
                    )
                } else {
                    Modifier
                }
            )
            .clip(OmniShapes.block)
            .drawBackground(OmniShapes.block) { background.value }
            .then(palette.innerBorder?.let { Modifier.border(OmniSizes.hairline, it, OmniShapes.block) } ?: Modifier)
            .padding(OmniSpacing.s12),
        verticalArrangement = Arrangement.spacedBy(OmniSpacing.s8),
    ) {
        if (selecting) {
            SelectableBlock(
                text = block.text,
                success = success,
                interactive = interactive,
                onCopySelection = onCopySelection,
            )
        } else {
            Text(
                text = annotated,
                style = OmniType.body.inBar,
                color = palette.textPrimary,
                maxLines = if (expanded) Int.MAX_VALUE else OmniGrab.COLLAPSED_LINES,
                overflow = TextOverflow.Ellipsis,
                // Small, user-driven size change inside one card ("Show more").
                modifier = Modifier.animateContentSize(if (reduced) snap() else OmniMotion.SpringLayout),
                onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
            )
            if (overflows || expanded) {
                Text(
                    text = if (expanded) "Show less" else "Show more",
                    style = OmniType.rowCaption.inBar.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .pressable(enabled = interactive) { expanded = !expanded },
                )
            }
            AnimatedVisibility(
                visible = success,
                enter = if (reduced) fadeIn(OmniMotion.reducedFade()) else expandVertically(OmniMotion.SpringLayout) + fadeIn(OmniMotion.morphTween()),
                exit = if (reduced) fadeOut(OmniMotion.reducedFade()) else shrinkVertically(OmniMotion.SpringLayout) + fadeOut(),
            ) {
                CopiedRow()
            }
        }
    }
}

/** Read-only selectable text with accent handles (from the theme) + "Copy selection". */
@Composable
private fun SelectableBlock(
    text: String,
    success: Boolean,
    interactive: Boolean,
    onCopySelection: (String) -> Unit,
) {
    val palette = LocalBarPalette.current
    val textStyle = remember(palette) { palette.type(OmniType.body).copy(color = palette.textPrimary) }
    val focusRequester = remember { FocusRequester() }
    var value by remember(text) { mutableStateOf(TextFieldValue(text, TextRange(0, text.length))) }
    val copyChip = remember {
        ChipUi(
            key = "copy-selection",
            label = "Copy selection",
            icon = Icons.Rounded.ContentCopy,
            tint = OmniColors.accent,
            successLabel = "Copied",
        )
    }
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (_: IllegalStateException) {
        }
    }

    BasicTextField(
        value = value,
        onValueChange = { changed -> value = changed.copy(text = text) },
        readOnly = true,
        textStyle = textStyle,
        cursorBrush = SolidColor(palette.accent),
        modifier = Modifier
            .fillMaxWidth()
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
            chip = copyChip,
            onClick = if (interactive && !selection.collapsed) {
                { onCopySelection(text.substring(selection.min, selection.max)) }
            } else {
                null
            },
            success = success,
        )
    }
}

@Composable
private fun CopiedRow() {
    val palette = LocalBarPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Rounded.Check,
            contentDescription = null,
            tint = palette.successContent,
            modifier = Modifier.size(OmniSizes.iconTiny),
        )
        Spacer(Modifier.width(OmniSpacing.s4))
        Text(text = "Copied", style = OmniType.chip.inBar, color = palette.successContent)
    }
}

/** Keeps the bar card's slot API small: a Box that only renders its content when [visible]. */
@Composable
fun GrabSection(visible: Boolean, content: @Composable () -> Unit) {
    val reduced = LocalReducedMotion.current
    AnimatedVisibility(
        visible = visible,
        enter = if (reduced) fadeIn(OmniMotion.reducedFade()) else expandVertically(OmniMotion.SpringLayout) + fadeIn(OmniMotion.SpringLayoutFloat),
        exit = if (reduced) fadeOut(OmniMotion.reducedFade()) else shrinkVertically(OmniMotion.SpringLayout) + fadeOut(OmniMotion.SpringLayoutFloat),
    ) {
        Box { content() }
    }
}
