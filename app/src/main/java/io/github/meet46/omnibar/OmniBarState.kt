package io.github.meet46.omnibar

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.meet46.omnibar.ui.components.ChipUi
import io.github.meet46.omnibar.ui.theme.BarStyle

/** A request to the laptop receiver from the bar (kept for Retry). */
sealed interface LaptopRequest {
    /** POST /clip. */
    data class Beam(val text: String) : LaptopRequest
    /** GET /pull ("From PC", "pull", "from pc"). */
    data object Pull : LaptopRequest
    /** POST /cmd ("pc lock|open|search", "Open on Laptop" chips). */
    data class Run(val command: LaptopCommand) : LaptopRequest
    /** POST /ghost/start (Ghost Keyboard chip, "ghost"): [app] names the phone app on the laptop. */
    data class Ghost(val app: String) : LaptopRequest
    /** Toolbar Lock / Unlock before the laptop's state is known: GET /lockstate, then lock it or hand over to pc unlock. */
    data object LockOrUnlock : LaptopRequest
    /** POST /clip/image (Beam with a picture on the phone's clipboard): the picture at [uri]. */
    data class BeamPicture(val uri: android.net.Uri) : LaptopRequest
}

/** True for requests that leave the laptop locked when they succeed. */
val LaptopRequest.locksLaptop: Boolean
    get() = this == LaptopRequest.LockOrUnlock || (this is LaptopRequest.Run && command.cmd == LaptopCommand.LOCK)

/**
 * State holder for the floating bar (the overlay's "ViewModel"). It outlives each open:
 * the overlay composition is created once (warm start) and [beginOpen] is called per open,
 * so opening only flips state instead of building the UI.
 *
 * Everything derived from scan results (chip UI models, caption, filtered blocks) is
 * computed here, outside composition.
 */
@Stable
class OmniBarState {

    /** Drives the open/close animation. */
    var visible by mutableStateOf(false)
        internal set

    /** Card is translucent only while cross-window blur is actually active. */
    var blurActive by mutableStateOf(false)
        internal set

    /** Bar style for this open (read from preferences on each open). */
    var barStyle by mutableStateOf(BarStyle.Glass)
        internal set

    /**
     * Glass: blurred screenshot behind the card, null until it's ready (or if unavailable).
     * Memory only; dropped when the bar closes.
     */
    var backdrop by mutableStateOf<GlassBackdrop?>(null)
        internal set

    /** Increments on every open; keys the "on open" effects. */
    var openId by mutableIntStateOf(0)
        private set

    /** Focus the input + show the keyboard on open (dashboard preview only). */
    var autoFocus by mutableStateOf(false)
        private set

    var text by mutableStateOf("")

    var chips by mutableStateOf<List<ScrapedChip>>(emptyList())
        private set
    var chipUis by mutableStateOf<List<ChipUi>>(emptyList())
        private set
    var chipsCaption by mutableStateOf<String?>(null)
        private set
    var blocks by mutableStateOf<List<TextBlock>>(emptyList())
        private set
    /** Timestamps and 1–2 character words: collapsed under "Show N more" at the list's end. */
    var demoted by mutableStateOf<List<TextBlock>>(emptyList())
        private set
    /** The "Show N more" group is expanded. */
    var showDemoted by mutableStateOf(false)

    /** Every grabbable block (shown + demoted), for "Grab text · N". */
    val grabCount: Int get() = blocks.size + demoted.size

    // ---- Pick text (on-screen boxes over the real screen) ----

    /** On-screen text pieces from the last scan, in reading order. */
    var pickItems by mutableStateOf<List<PickItem>>(emptyList())
        private set
    /** Pick text is showing: the bar is hidden and every piece of text gets a box. */
    var pickMode by mutableStateOf(false)
        private set
    /** Grab text was tapped and the screen is being read again first: the card is hidden. */
    var pickPreparing by mutableStateOf(false)
    /** The last read found a web page still building its tree: Pick text reads it again. */
    var webSparse by mutableStateOf(false)
        private set

    /** The card is out of the way (Pick text, or getting ready for it). */
    val cardHidden: Boolean get() = pickMode || pickPreparing
    /** Selected boxes: item index → the text it contributes (all of it, or a chosen part). */
    var pickSelection by mutableStateOf<Map<Int, String>>(emptyMap())
        private set
    /** Box whose text is open for choosing a part (long-press), or null. */
    var pickEditing by mutableStateOf<Int?>(null)
        private set
    /** Text Pick text handed to the bar to beam (the bar shows the beam's progress). */
    var pendingBeam by mutableStateOf<String?>(null)

    /** The picked text, in reading order, for Copy / Beam. */
    val pickedText: String
        get() = PickText.join(pickSelection.mapNotNull { (index, text) -> pickItems.getOrNull(index)?.let { it to text } })

    fun enterPick() {
        if (pickItems.isEmpty()) return
        text = ""
        feedback = null
        grabMode = false
        selectingKey = null
        pickSelection = emptyMap()
        pickEditing = null
        pickPreparing = false
        pickMode = true
    }

    /** Back to the bar (Cancel, Back, Beam). */
    fun exitPick() {
        pickMode = false
        pickSelection = emptyMap()
        pickEditing = null
    }

    /** The "List" icon: the old Grab text list instead of boxes. */
    fun pickToList() {
        exitPick()
        if (grabCount > 0) grabMode = true
    }

    /** Tap: select (all of its text) or deselect a box. */
    fun togglePick(index: Int) {
        val item = pickItems.getOrNull(index) ?: return
        pickSelection = if (index in pickSelection) pickSelection - index else pickSelection + (index to item.text)
    }

    /** Long-press: choose part of a box's text. */
    fun editPick(index: Int) {
        if (index in pickItems.indices) pickEditing = index
    }

    /** The chosen part becomes the box's selected text. */
    fun applyPickPart(index: Int, part: String) {
        pickEditing = null
        if (part.isNotBlank() && index in pickItems.indices) pickSelection = pickSelection + (index to part)
    }

    fun closePickEditor() {
        pickEditing = null
    }

    /** First scan of this open is still running (shimmer placeholders are shown). */
    var loading by mutableStateOf(false)
        private set

    /** A user-triggered Re-scan is running. */
    var scanning by mutableStateOf(false)

    /** Transient inline feedback (rescan result, soft error, loading). */
    var feedback by mutableStateOf<PreviewUi?>(null)
    /** Enter / preview tap succeeded: the preview pill shows this success morph, then closes. */
    var successPreview by mutableStateOf<PreviewUi?>(null)
    var successKey by mutableStateOf<String?>(null)

    /**
     * What the input means, re-parsed only when the text changes (never in composition).
     * With Ghost Keyboard off, "ghost" is just text.
     */
    val command: Command by derivedStateOf {
        val parsed = CommandRouter.parse(text)
        if (parsed == Command.Ghost && !GhostKeyboard.enabledNow) Command.Text(text.trim()) else parsed
    }

    /** Live math/command preview; disabled while the Grab text list is open. */
    val commandPreview: PreviewUi? by derivedStateOf {
        if (grabMode) null else command.toPreview()
    }

    /**
     * The chips right under the input: a typed link's "Open on Phone" / "Open on Laptop", or
     * "snap"'s "Camera" / "Photos" (none while filtering Grab text).
     */
    val linkChips: List<ChipUi> by derivedStateOf {
        when {
            grabMode -> emptyList()
            command is Command.OpenLink -> LinkChips.all
            command == Command.Snap -> SnapChips.all
            else -> emptyList()
        }
    }

    // ---- Recent history ----

    internal var historyManager: HistoryManager? = null
    var history by mutableStateOf<List<String>>(emptyList())
        private set
    var historyChips by mutableStateOf<List<ChipUi>>(emptyList())
        private set
    /** "Recent" toggle: shows the history row under the chips. */
    var showRecent by mutableStateOf(false)

    fun addToHistory(value: String) {
        applyHistory(historyManager?.add(value) ?: HistoryManager.added(history, value))
    }

    fun removeFromHistory(value: String) {
        applyHistory(historyManager?.remove(value) ?: history.filter { it != value })
    }

    private fun applyHistory(items: List<String>) {
        history = items
        historyChips = items.map { historyChip(it) }
        if (items.isEmpty()) showRecent = false
    }

    /** "Grab text" list is open; the input filters blocks instead of running commands. */
    var grabMode by mutableStateOf(false)

    /** A laptop request (beam, From PC, laptop command) is in flight; others are ignored. */
    var laptopBusy by mutableStateOf(false)

    /** Last laptop request, for the Retry button after a hard error. */
    var lastLaptopRequest: LaptopRequest? = null

    /**
     * The laptop is locked (the toolbar shows Unlock); null = unknown (no answer). Kept between
     * opens and asked again on every open.
     */
    var laptopLocked by mutableStateOf<Boolean?>(null)

    /**
     * The laptop didn't answer this open (asleep: its Wi-Fi is off in standby, or switched off):
     * the toolbar shows Asleep, and tapping it waits for the laptop to be woken.
     */
    var laptopAsleep by mutableStateOf(false)

    /** Block currently in long-press selection mode (by its text, which is unique in the list). */
    var selectingKey by mutableStateOf<String?>(null)

    val closing: Boolean get() = successPreview != null || successKey != null

    /** Blocks shown in the Grab list: filtered by the input while grab mode is open. */
    val visibleBlocks: List<TextBlock> by derivedStateOf {
        if (grabMode) TextBlocks.filter(blocks, text) else blocks
    }

    /** Demoted blocks matching the filter (shown only while the group is expanded). */
    val visibleDemoted: List<TextBlock> by derivedStateOf {
        if (grabMode) TextBlocks.filter(demoted, text) else demoted
    }

    /** What Copy all / Beam take: the shown blocks, plus the demoted ones when expanded. */
    val copyableBlocks: List<TextBlock> by derivedStateOf {
        if (showDemoted) visibleBlocks + visibleDemoted else visibleBlocks
    }

    /** Re-scan supplied by whoever opened the bar (captures windows itself, walks off-main). */
    var rescan: suspend () -> BarContent = { BarContent.fallback() }
        internal set

    /** Resets per-open state; the bar starts with shimmer placeholders until [setContent]. */
    fun beginOpen(autoFocus: Boolean) {
        clearTransient()
        backdrop = null
        applyContent(EMPTY)
        applyHistory(historyManager?.items().orEmpty())
        showRecent = false
        loading = true
        this.autoFocus = autoFocus
        openId++
    }

    /** Applies scan results. Mapping to UI models happens here, not in composition. */
    fun setContent(content: BarContent) {
        applyContent(content)
        loading = false
    }

    /** Frees the lists once the bar is hidden (the composition stays alive offscreen). */
    fun clearAfterClose() {
        clearTransient()
        backdrop = null
        applyContent(EMPTY)
        loading = false
    }

    private fun clearTransient() {
        text = ""
        feedback = null
        successPreview = null
        successKey = null
        showRecent = false
        laptopBusy = false
        lastLaptopRequest = null
        scanning = false
        grabMode = false
        selectingKey = null
        exitPick()
        pickPreparing = false
        pendingBeam = null
    }

    private fun applyContent(content: BarContent) {
        chips = content.chips
        chipUis = content.chips.map { it.toUi() }
        chipsCaption = if (content.chips.isNotEmpty() && ChipParser.isFallback(content.chips)) FALLBACK_CAPTION else null
        blocks = content.blocks
        demoted = content.demoted
        showDemoted = false
        if (grabMode && content.blockCount == 0) grabMode = false
        selectingKey = null
        // New items mean new indexes: a selection on the old ones no longer applies.
        pickItems = content.pickItems
        webSparse = content.webSparse
        if (pickMode) {
            if (content.pickItems.isEmpty()) exitPick() else {
                pickSelection = emptyMap()
                pickEditing = null
            }
        }
    }

    companion object {
        const val FALLBACK_CAPTION = "Nothing to grab here. Quick actions:"
        const val HISTORY_KEY_PREFIX = "history:"
        private val EMPTY = BarContent(emptyList(), emptyList())
    }
}
