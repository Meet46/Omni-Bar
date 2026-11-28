package io.github.meet46.omnibar

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * One scrape: all visible strings (for chips), positioned text blocks (for "Grab text") and
 * the demoted ones (timestamps, 1–2 character words) for its collapsed "Show N more" group.
 */
data class ScrapeResult(
    val texts: List<String>,
    val blocks: List<TextBlock>,
    val demoted: List<TextBlock>,
    /** On-screen pieces (smallest text nodes with bounds) for "Pick text". */
    val picks: List<PickItem>,
    /** A web page was still building its accessibility tree: read again before picking. */
    val webSparse: Boolean = false,
)

/**
 * Reads other apps' windows through [GrabExtractor]. The window list is captured at trigger
 * time ([captureWindows]); our own package is always skipped, so the walk can run in parallel
 * with the bar opening, and Re-scan (which captures with the bar hidden) reads the app below.
 * [scrape] blocks; call it off the main thread.
 */
object ScreenScraper {

    private const val TAG = "OmniScan"

    /** Web views build their tree only once asked: poll quickly until it arrives (~640 ms max). */
    private const val WEB_RETRY_MS = 80L
    private const val WEB_MAX_RETRIES = 8

    /** Live accessibility nodes as a [NodeTree]. */
    private object LiveTree : NodeTree<AccessibilityNodeInfo> {
        private val bounds = Rect()

        override fun info(node: AccessibilityNodeInfo): NodeInfo {
            node.getBoundsInScreen(bounds)
            return NodeInfo(
                text = node.text?.toString(),
                contentDescription = node.contentDescription?.toString(),
                hintText = node.hintText?.toString(),
                className = node.className?.toString(),
                viewId = node.viewIdResourceName,
                left = bounds.left,
                top = bounds.top,
                right = bounds.right,
                bottom = bounds.bottom,
                visibleToUser = node.isVisibleToUser,
                clickable = node.isClickable,
                editable = node.isEditable,
                password = node.isPassword,
                showingHint = node.isShowingHintText,
            )
        }

        override fun childCount(node: AccessibilityNodeInfo): Int = node.childCount
        override fun child(node: AccessibilityNodeInfo, index: Int): AccessibilityNodeInfo? = node.getChild(index)
        override fun release(node: AccessibilityNodeInfo) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                node.recycle()
            }
        }
    }

    /**
     * Captures the window list. Call on the main thread AT TRIGGER TIME (before or as the
     * overlay is added); the walk itself can then run on a background dispatcher.
     */
    fun captureWindows(service: AccessibilityService): List<AccessibilityWindowInfo> = try {
        dropCache(service)
        service.windows.orEmpty()
    } catch (_: Exception) {
        emptyList()
    }

    /**
     * Forgets every cached window and node, so the next reads come fresh from the apps.
     * The service's cache is kept current by the events it receives (the config subscribes
     * to all of them); on Android 14+ it's also cleared before every read, so a scan never
     * sees a screen that's gone (a previous page, a closed keyboard, scrolled-away items).
     */
    fun dropCache(service: AccessibilityService) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                service.clearCache()
            } catch (_: Exception) {
                // Reads still work; they may just come from the event-maintained cache.
            }
        }
    }

    /**
     * Walks the app windows in [windows] (rootInActiveWindow if there are none) completely:
     * no time limit, so the same screen always gives the same result (the bar shows
     * "Reading screen…" meanwhile). If a web view's tree is empty or tiny (WebViews build it
     * lazily, on the first request), polls every [WEB_RETRY_MS], up to [WEB_MAX_RETRIES]
     * times, and reports it once through [onWebRetry].
     *
     * A retry never replaces a better read: while our full-screen bar is on top, the system
     * stops letting accessibility read the app below, so a late retry can come back empty.
     * The read with the most text wins, and retries stop as soon as one reads less. Read with
     * the bar out of the way (OverlayController.withOverlayHidden) for retries that count.
     */
    fun scrape(
        service: AccessibilityService,
        windows: List<AccessibilityWindowInfo>,
        /** For the log: "first scan" / "re-scan". */
        label: String = "scan",
        /**
         * Called (once, from this thread) when a web view is still building its tree and the
         * scan starts polling for it, so the bar can wait longer before taking focus.
         */
        onWebRetry: () -> Unit = {},
    ): ScrapeResult {
        val started = SystemClock.uptimeMillis()
        val screen = screenSize(service)
        var retries = 0
        var best: TreeWalk? = null
        var bestText = -1
        while (true) {
            // Fresh nodes for every attempt (a web retry must see the newly built tree).
            dropCache(service)
            val roots = roots(service, windows)
            val walk = try {
                GrabExtractor.walk(LiveTree, roots, screen.width(), screen.height())
            } catch (e: Exception) {
                Log.i(TAG, "$label: walk failed (${e.javaClass.simpleName})")
                TreeWalk(emptyList(), capped = false)
            }
            val text = GrabExtractor.textNodeCount(walk)
            if (text < bestText) {
                Log.i(TAG, "$label: retry read less ($text text nodes, had $bestText): the window is covered, keeping the earlier read")
                break
            }
            best = walk
            bestText = text
            if (retries < WEB_MAX_RETRIES && GrabExtractor.webContentSparse(walk, screen.width(), screen.height())) {
                if (retries == 0) onWebRetry()
                retries++
                Log.i(TAG, "$label: web content empty or tiny (${walk.nodes.size} nodes), retry $retries in $WEB_RETRY_MS ms")
                Thread.sleep(WEB_RETRY_MS)
                continue
            }
            break
        }
        val walk = best ?: TreeWalk(emptyList(), capped = false)
        val webSparse = GrabExtractor.webContentSparse(walk, screen.width(), screen.height())
        val extraction = GrabExtractor.extract(walk, screen.width(), screen.height())
        Log.i(
            TAG,
            "$label: ${walk.nodes.size} nodes${if (walk.capped) " (node limit reached)" else ""}, " +
                "${extraction.blocks.size} blocks kept, ${extraction.demoted.size} demoted, " +
                "${extraction.picks.size} pick items, " +
                "${extraction.texts.size} chip texts, $retries web retries${if (webSparse) " (page still loading)" else ""}, " +
                "${SystemClock.uptimeMillis() - started} ms",
        )
        return ScrapeResult(extraction.texts, extraction.blocks, extraction.demoted, extraction.picks, webSparse)
    }

    /** Roots of the other apps' windows (fetched fresh, so a retry sees new content). */
    private fun roots(service: AccessibilityService, windows: List<AccessibilityWindowInfo>): List<AccessibilityNodeInfo> {
        val own = service.packageName
        val roots = ArrayList<AccessibilityNodeInfo>()
        try {
            if (windows.isEmpty()) {
                service.rootInActiveWindow?.let { if (it.packageName?.toString() != own) roots += it }
            } else {
                for (window in windows) {
                    // Only app windows: fetching other roots (e.g. our own window, answered by
                    // our busy main thread) can be slow.
                    if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                    val root = window.root ?: continue
                    if (root.packageName?.toString() == own) LiveTree.release(root) else roots += root
                }
            }
        } catch (_: Exception) {
            // Use whatever was collected.
        }
        return roots
    }

    /** The full screen in px (node bounds are screen coordinates). */
    private fun screenSize(service: AccessibilityService): Rect {
        val wm = service.getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            wm.currentWindowMetrics.bounds
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm?.defaultDisplay?.getRealMetrics(metrics) ?: metrics.setTo(service.resources.displayMetrics)
            Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
        }
    }
}
