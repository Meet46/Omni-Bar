package io.github.meet46.omnibar

import io.github.meet46.omnibar.ui.theme.inBar

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Constraints
import io.github.meet46.omnibar.ui.components.drawBorder
import io.github.meet46.omnibar.ui.components.pressable
import io.github.meet46.omnibar.ui.components.tick
import io.github.meet46.omnibar.ui.theme.LocalBarPalette
import io.github.meet46.omnibar.ui.theme.LocalReducedMotion
import io.github.meet46.omnibar.ui.theme.OmniMotion
import io.github.meet46.omnibar.ui.theme.OmniShapes
import io.github.meet46.omnibar.ui.theme.OmniSizes
import io.github.meet46.omnibar.ui.theme.OmniSpacing
import io.github.meet46.omnibar.ui.theme.OmniType
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The bar's own text selection menu (Cut / Copy / Paste / Select all).
 *
 * The platform floating toolbar (an ActionMode) never shows inside our WindowManager overlay
 * window, so long-pressing the input showed nothing. Compose 1.10 text fields ask
 * [LocalTextContextMenuToolbarProvider] for that menu (the new context menu is on by default,
 * so LocalTextToolbar is no longer consulted); we provide one that draws a small pill in our
 * own window, above the selection.
 *
 * The items come from the text field, which already leaves out actions that don't apply
 * (no Copy/Cut without a selection, no Paste with an empty clipboard). Only Copy and Cut
 * write the clipboard, and only when tapped.
 */
class BarTextMenuState : TextContextMenuProvider {

    /** One open menu: what to show, and the session the text field (or we) close. */
    internal class Shown(val dataProvider: TextContextMenuDataProvider) : TextContextMenuSession {
        var continuation: CancellableContinuation<Unit>? = null

        override fun close() {
            continuation?.let { if (it.isActive) it.resume(Unit) }
        }
    }

    internal var shown by mutableStateOf<Shown?>(null)
        private set

    /** The host layout (fills the window from its top-left). */
    internal var anchor: LayoutCoordinates? = null

    /** The menu pill, in root (window) coordinates. */
    internal var bounds: Rect = Rect.Zero

    /** A newer request (e.g. another long-press) cancels the open one. */
    private val mutex = MutatorMutex()

    /** Called by the text field; suspends while the menu is open. */
    override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
        mutex.mutate {
            val menu = Shown(dataProvider)
            try {
                shown = menu
                suspendCancellableCoroutine { continuation -> menu.continuation = continuation }
            } finally {
                if (shown === menu) {
                    shown = null
                    bounds = Rect.Zero
                }
            }
        }
    }

    /** Hides the menu if it's showing. */
    fun close() {
        shown?.close()
    }
}

/** The bar's text menu, so the input can hide it while typing. */
val LocalBarTextMenu = staticCompositionLocalOf<BarTextMenuState?> { null }

/** Actions shown, in this order when present. */
private val MENU_KEYS = listOf(
    TextContextMenuKeys.CutKey,
    TextContextMenuKeys.CopyKey,
    TextContextMenuKeys.PasteKey,
    TextContextMenuKeys.SelectAllKey,
)

private const val MENU_APPEAR_SCALE = 0.9f

/**
 * Provides the bar's text menu to [content] (the whole overlay). [modifier] must fill the
 * window from its top-left, so root coordinates match. A touch anywhere outside the menu
 * (including the start of a scroll) hides it.
 */
@Composable
fun ProvideBarTextMenu(state: BarTextMenuState, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalTextContextMenuToolbarProvider provides state,
        LocalBarTextMenu provides state,
    ) {
        Box(
            modifier = modifier
                .onGloballyPositioned { state.anchor = it }
                .pointerInput(state) {
                    awaitEachGesture {
                        // Observe only (Initial pass, nothing consumed): the touch still reaches the bar.
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (state.shown != null && !state.bounds.contains(down.position)) state.close()
                    }
                },
        ) {
            content()
            val shown = state.shown
            val anchor = state.anchor
            if (shown != null && anchor != null) {
                // Keyed: a new menu animates in afresh.
                key(shown) { BarTextMenu(state, shown, shown.dataProvider) { anchor } }
            }
        }
    }
}

@Composable
private fun BarTextMenu(
    state: BarTextMenuState,
    session: TextContextMenuSession,
    dataProvider: TextContextMenuDataProvider,
    anchor: () -> LayoutCoordinates,
) {
    val palette = LocalBarPalette.current
    val haptics = LocalHapticFeedback.current
    val reduced = LocalReducedMotion.current
    val components = dataProvider.data().components
    val items = MENU_KEYS.mapNotNull { key -> components.firstOrNull { it.key == key } as? TextContextMenuItem }
    if (items.isEmpty()) return

    val appear = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, OmniMotion.SpringPress) }

    val shape = OmniShapes.pill
    Row(
        modifier = Modifier
            .placeAboveSelection(dataProvider, anchor)
            .onGloballyPositioned { state.bounds = it.boundsInRoot() }
            .graphicsLayer {
                val t = appear.value
                alpha = t.coerceIn(0f, 1f)
                val scale = MENU_APPEAR_SCALE + (1f - MENU_APPEAR_SCALE) * t
                scaleX = scale
                scaleY = scale
            }
            .shadow(OmniSizes.textMenuElevation, shape)
            .clip(shape)
            // No backdrop to frost behind a small menu: the opaque glass tint (Obsidian: the
            // opaque surface) keeps the labels readable over anything.
            .background(if (palette.glass) palette.cardColor else palette.cardColorOpaque)
            .drawBorder(OmniSizes.hairline, shape) { palette.innerBorder ?: palette.divider }
            .padding(horizontal = OmniSpacing.s4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            Box(
                modifier = Modifier
                    .heightIn(min = OmniSizes.touchTarget)
                    .pressable(onClickLabel = item.label) {
                        haptics.tick()
                        item.onClick(session)
                        session.close()
                    }
                    .padding(horizontal = OmniSpacing.s12),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = item.label, style = OmniType.toolbar.inBar, color = palette.textPrimary, maxLines = 1)
            }
        }
    }
}

/**
 * Places the menu centred above the selection (below it if there's no room above), kept
 * inside the window. The layout fills the parent so the placed menu stays hit-testable.
 */
private fun Modifier.placeAboveSelection(
    dataProvider: TextContextMenuDataProvider,
    anchor: () -> LayoutCoordinates,
): Modifier = layout { measurable, constraints ->
    val menu = measurable.measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight))
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    layout(width, height) {
        val coordinates = anchor()
        if (!coordinates.isAttached) return@layout
        val selection = dataProvider.contentBounds(coordinates)
        val gap = OmniSizes.textMenuGap.roundToPx()
        val x = (selection.center.x - menu.width / 2f).roundToInt()
            .coerceIn(gap, max(gap, width - menu.width - gap))
        val above = (selection.top - menu.height - gap).roundToInt()
        val y = if (above >= gap) above else (selection.bottom + gap).roundToInt()
        menu.place(x, y.coerceIn(0, max(0, height - menu.height)))
    }
}
