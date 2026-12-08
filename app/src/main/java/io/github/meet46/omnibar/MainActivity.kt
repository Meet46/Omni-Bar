package io.github.meet46.omnibar

import io.github.meet46.omnibar.ui.theme.DashText
import androidx.compose.foundation.isSystemInDarkTheme
import io.github.meet46.omnibar.ui.theme.LocalDashType
import io.github.meet46.omnibar.ui.theme.DashType
import io.github.meet46.omnibar.ui.theme.BarStyle
import io.github.meet46.omnibar.ui.theme.ProvideBarPalette
import io.github.meet46.omnibar.ui.theme.rememberBarPalette
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.remember
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.ui.unit.dp
import io.github.meet46.omnibar.ui.components.MorphLoader
import io.github.meet46.omnibar.ui.components.MorphMark
import io.github.meet46.omnibar.ui.theme.DashColors
import io.github.meet46.omnibar.ui.theme.LocalDashColors
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.lifecycleScope
import io.github.meet46.omnibar.ui.components.OmniTextField
import io.github.meet46.omnibar.ui.components.SecondaryPillButton
import io.github.meet46.omnibar.ui.components.confirm
import io.github.meet46.omnibar.ui.components.reject
import io.github.meet46.omnibar.ui.theme.OmniShapes
import kotlinx.coroutines.launch
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.togetherWith
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import io.github.meet46.omnibar.ui.components.AccentPillButton
import io.github.meet46.omnibar.ui.components.GroupedCard
import io.github.meet46.omnibar.ui.components.IconTile
import io.github.meet46.omnibar.ui.components.OmniSwitch
import io.github.meet46.omnibar.ui.components.toggle
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.ui.semantics.Role
import io.github.meet46.omnibar.ui.components.RowDivider
import io.github.meet46.omnibar.ui.components.SectionHeader
import io.github.meet46.omnibar.ui.components.SegmentedControl
import io.github.meet46.omnibar.ui.components.StatusPill
import io.github.meet46.omnibar.ui.components.pressable
import io.github.meet46.omnibar.ui.components.tick
import io.github.meet46.omnibar.ui.theme.LocalReducedMotion
import io.github.meet46.omnibar.ui.theme.OmniBarTheme
import io.github.meet46.omnibar.ui.theme.OmniColors
import io.github.meet46.omnibar.ui.theme.OmniMotion
import io.github.meet46.omnibar.ui.theme.OmniSizes
import io.github.meet46.omnibar.ui.theme.OmniSpacing
import io.github.meet46.omnibar.ui.theme.OmniType
import kotlinx.coroutines.delay

private val TriggerOptions = listOf("Volume ↓", "Volume ↑")
/** Segment order of the Bar style picker. */
private val BarStyleOrder = listOf(BarStyle.Glass, BarStyle.Flex, BarStyle.Obsidian)
private val BarStyleOptions = listOf("Glass", "Flex", "Obsidian")

/**
 * Hero backdrop: a soft diagonal gradient in the wallpaper colours, deep tones behind a dark
 * bar preview and light ones behind a light one.
 */
private fun heroGradient(dash: DashColors, dark: Boolean): Brush = Brush.linearGradient(
    // A light (Flex) dashboard has light containers already.
    if (dark || dash.light) {
        listOf(dash.primaryContainer, dash.tertiaryContainer, dash.card)
    } else {
        listOf(dash.primary, dash.tertiary, dash.onSecondaryContainer)
    }
)
/** Scrolled this far, the status-bar backing is fully the page colour. */
private val STATUS_SCRIM_FADE = 24.dp

/** Omni Expressive entrance. */
private val ENTER_RISE = 24.dp
private const val ENTER_STAGGER_MS = 45L
private const val ENTER_DAMPING = 0.8f
private const val ENTER_STIFFNESS = 320f

/** Omni Expressive header glow: two soft wallpaper lights behind the title and hero; scrolls with them. */
private val GLOW_A_CENTER_Y = 90.dp
private val GLOW_A_RADIUS = 300.dp
private val GLOW_B_CENTER_Y = 260.dp
private val GLOW_B_RADIUS = 260.dp
private const val GLOW_A_X = 0.12f
private const val GLOW_B_X = 0.92f

private fun Modifier.headerGlow(a: Color, b: Color): Modifier = drawBehind {
    if (a.alpha == 0f && b.alpha == 0f) return@drawBehind
    drawRect(
        Brush.radialGradient(
            colors = listOf(a, a.copy(alpha = 0f)),
            center = Offset(size.width * GLOW_A_X, GLOW_A_CENTER_Y.toPx()),
            radius = GLOW_A_RADIUS.toPx(),
        )
    )
    drawRect(
        Brush.radialGradient(
            colors = listOf(b, b.copy(alpha = 0f)),
            center = Offset(size.width * GLOW_B_X, GLOW_B_CENTER_Y.toPx()),
            radius = GLOW_B_RADIUS.toPx(),
        )
    )
}

private const val NOTICE_VISIBLE_MS = 4000L
private const val NOT_FOUND = "No receiver with this PIN on this network: is it running, and is the laptop on the same Wi-Fi or hotspot?"
private const val TEST_MESSAGE = "Hello from Omni-Bar ✓"
private const val MAX_IP_CHARS = 39
private const val MAX_PORT_CHARS = 5
private const val PIN_LENGTH = 4

private val SetupSteps = listOf(
    "Install Python from python.org (tick \"Add python.exe to PATH\").",
    "Copy the script (Copy Windows Script) into a folder on the laptop and open Terminal there.",
    "Run the command above once. From then on the receiver starts by itself with Windows; its icon next to the clock shows it's on (click it to stop or start).",
    "Tap Find my laptop (or type the IP it prints).",
    "If it can't connect: set your Wi-Fi network profile to Private and allow Python through Windows Firewall.",
)

/** Result of "Test Beam to Windows 11", shown inline in the bridge card. */
private sealed interface BridgeTest {
    data object Idle : BridgeTest
    data object Running : BridgeTest
    /** [scriptVersion]: v2 has /pull and /cmd, v5 pictures (Snap to Laptop); 0 = unknown. */
    data class Ok(val host: String, val scriptVersion: Int) : BridgeTest
    data class Failed(val message: String) : BridgeTest
    /** Find my laptop is looking on this network. */
    data object Searching : BridgeTest
}

class MainActivity : ComponentActivity() {

    private val preferences by lazy { PreferencesManager(this) }
    private var previewController: OverlayController? = null

    private var overlayReady by mutableStateOf(false)
    private var shortcutReady by mutableStateOf(false)
    private var accessibilityReady by mutableStateOf(false)
    private var batteryReady by mutableStateOf(false)
    private var localNetworkReady by mutableStateOf(false)
    private var barStyle by mutableStateOf(BarStyle.Glass)
    private var triggerKey by mutableStateOf(PreferencesManager.TRIGGER_VOLUME_DOWN)
    private var edgePillEnabled by mutableStateOf(false)

    /** Inline warning under the hero button (the dashboard never uses Toasts). */
    private var notice by mutableStateOf<String?>(null)

    /** The entrance rise has played (it plays once per screen, not on every recomposition). */
    private var entered = false

    // Windows 11 Bridge
    private var laptopIp by mutableStateOf("")
    private var portText by mutableStateOf("")
    private var pinText by mutableStateOf("")
    private var bridgeTest by mutableStateOf<BridgeTest>(BridgeTest.Idle)
    /** Goes up when the phone connects to the laptop: the NameDrop-style ripple plays. */
    private var connectRipple by mutableStateOf(0)
    /** Inline confirmation in the bridge card ("Script copied"). */
    private var bridgeNote by mutableStateOf<String?>(null)
    private var setupExpanded by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        triggerKey = preferences.triggerKey
        edgePillEnabled = preferences.edgePillEnabled
        barStyle = preferences.barStyle
        laptopIp = preferences.laptopIp
        portText = preferences.laptopPort.toString()
        pinText = preferences.pin
        refreshStatuses()
        setContent {
            OmniBarTheme {
                // Omni Expressive: the dashboard takes its colours from the wallpaper (API 31+).
                // Bar style Flex: it matches the Flex bar (light / dark mode, Google Sans Flex).
                val context = LocalContext.current
                val configuration = LocalConfiguration.current
                val dark = isSystemInDarkTheme()
                val flex = barStyle == BarStyle.Flex
                val dash = remember(configuration, flex, dark) {
                    if (flex) DashColors.flex(context, dark) else DashColors.wallpaper(context)
                }
                val type = remember(dash) { DashType(dash) }
                // Status / navigation bar icons dark on a light dashboard, light on a dark one.
                LaunchedEffect(dash.light) {
                    val bars = if (dash.light) {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
                }
                CompositionLocalProvider(LocalDashColors provides dash, LocalDashType provides type) {
                    ConnectRipple(trigger = connectRipple) { Dashboard() }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatuses()
    }

    override fun onDestroy() {
        previewController?.dismissNow()
        previewController = null
        super.onDestroy()
    }

    private fun refreshStatuses() {
        overlayReady = Settings.canDrawOverlays(this)
        accessibilityReady = isAccessibilityServiceEnabled()
        batteryReady = getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(packageName) == true
        localNetworkReady = LocalNetworkAccess.granted(this)
        shortcutReady = PaymentGuard.shortcutReady(this)
        if (overlayReady) notice = null
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val component = ComponentName(this, OmniAccessibilityService::class.java)
        return enabled.contains(component.flattenToString(), ignoreCase = true) ||
            enabled.contains(component.flattenToShortString(), ignoreCase = true)
    }

    private fun launchPreview() {
        if (!Settings.canDrawOverlays(this)) {
            notice = "Allow 'Display over other apps' for Omni-Bar first."
            openOverlaySettings()
            return
        }
        val service = OmniAccessibilityService.instance
        if (service != null) {
            service.openBar(autoFocus = true)
        } else {
            // No accessibility service = no screen reading: show the quick-action fallback chips.
            val controller = previewController
                ?: OverlayController(applicationContext).also { previewController = it }
            controller.show(
                autoFocus = true,
                firstScan = { BarContent.fallback() },
                rescan = { BarContent.fallback() },
            )
        }
    }

    private fun openOverlaySettings() {
        safeStart(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        ) {
            safeStart(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
        }
    }

    private fun openAccessibilitySettings() {
        safeStart(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun openBatterySettings() {
        safeStart(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        ) {
            safeStart(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    /**
     * Checklist Fix: shows the system prompt, or opens App Info once Android stops showing it
     * (denied twice / "Don't ask again": asked before and no rationale is offered any more).
     */
    private fun fixLocalNetwork() {
        if (LocalNetworkAccess.granted(this)) {
            refreshStatuses()
            return
        }
        val permanentlyDenied = preferences.localNetworkAsked &&
            !shouldShowRequestPermissionRationale(LocalNetworkAccess.PERMISSION)
        if (permanentlyDenied) {
            openAppInfo()
        } else {
            requestLocalNetwork(thenTest = false)
        }
    }

    private fun openAppInfo() {
        safeStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun safeStart(intent: Intent, onFailure: (() -> Unit)? = null) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            if (onFailure != null) {
                onFailure()
            } else {
                notice = "Couldn't open that settings screen on this phone."
            }
        }
    }

    private fun setEdgePill(enabled: Boolean) {
        preferences.edgePillEnabled = enabled
        edgePillEnabled = enabled
    }

    private fun selectTrigger(key: String) {
        preferences.triggerKey = key
        triggerKey = preferences.triggerKey
    }

    private fun selectBarStyle(style: BarStyle) {
        preferences.barStyle = style
        barStyle = preferences.barStyle
    }

    // ---- Windows 11 Bridge (saved on every change) ----

    private fun updateIp(value: String) {
        // IPv4, or IPv6 (hex digits and colons) as Find my laptop may fill in.
        laptopIp = value.filter { it.isDigit() || it == '.' || it == ':' || it.lowercaseChar() in 'a'..'f' }.take(MAX_IP_CHARS)
        preferences.laptopIp = laptopIp.trim()
        bridgeTest = BridgeTest.Idle
    }

    private fun updatePort(value: String) {
        portText = value.filter { it.isDigit() }.take(MAX_PORT_CHARS)
        PcBridgeRules.parsePort(portText)?.let { preferences.laptopPort = it }
        bridgeTest = BridgeTest.Idle
    }

    private fun updatePin(value: String) {
        pinText = value.filter { it.isDigit() }.take(PIN_LENGTH)
        if (PcBridgeRules.isValidPin(pinText)) preferences.pin = pinText
        bridgeTest = BridgeTest.Idle
    }

    /** Android 17+: LAN access is a runtime permission; asked for from Test Beam. */
    private val localNetworkPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        preferences.localNetworkAsked = true
        localNetworkReady = granted
        val thenTest = testAfterPermission
        testAfterPermission = false
        if (!thenTest) return@registerForActivityResult
        if (granted) {
            runBeamTest()
        } else {
            bridgeTest = BridgeTest.Failed(LocalNetworkAccess.NOT_GRANTED)
        }
    }

    /** The pending permission request came from Test Beam (run the test once granted). */
    private var testAfterPermission = false

    private fun requestLocalNetwork(thenTest: Boolean) {
        testAfterPermission = thenTest
        localNetworkPermission.launch(LocalNetworkAccess.PERMISSION)
    }

    /** Pings the laptop, then sends a hello message; the result shows inline. */
    private fun testBeam() {
        if (bridgeTest == BridgeTest.Running) return
        if (!LocalNetworkAccess.granted(this)) {
            val permanentlyDenied = preferences.localNetworkAsked &&
                !shouldShowRequestPermissionRationale(LocalNetworkAccess.PERMISSION)
            if (permanentlyDenied) {
                bridgeTest = BridgeTest.Failed(LocalNetworkAccess.NOT_GRANTED)
            } else {
                requestLocalNetwork(thenTest = true)
            }
            return
        }
        runBeamTest()
    }

    private fun runBeamTest() {
        if (bridgeTest == BridgeTest.Running) return
        bridgeTest = BridgeTest.Running
        val ip = preferences.laptopIp.trim()
        val port = preferences.laptopPort
        val pin = preferences.pin
        lifecycleScope.launch {
            bridgeTest = PcBridgeClient.ping(applicationContext, ip, port, pin).fold(
                onSuccess = { laptop ->
                    // The ping may have found the laptop at a new address (Find my laptop).
                    val now = preferences.laptopIp.trim()
                    if (now != laptopIp.trim()) laptopIp = now
                    PcBridgeClient.send(applicationContext, now, port, pin, TEST_MESSAGE).fold(
                        onSuccess = {
                            // The bar's loading pills say "Getting from <host>…".
                            preferences.rememberLaptopHost(now, laptop.host)
                            connectRipple++
                            BridgeTest.Ok(laptop.host, laptop.scriptVersion)
                        },
                        onFailure = { BridgeTest.Failed(it.beamMessage) },
                    )
                },
                onFailure = { BridgeTest.Failed(it.beamMessage) },
            )
        }
    }

    /** Find my laptop: looks for the receiver on this Wi-Fi / hotspot and keeps its address. */
    private fun findLaptop() {
        if (bridgeTest == BridgeTest.Running || bridgeTest == BridgeTest.Searching) return
        if (!LocalNetworkAccess.granted(this)) {
            bridgeTest = BridgeTest.Failed(LocalNetworkAccess.NOT_GRANTED)
            return
        }
        bridgeTest = BridgeTest.Searching
        val port = preferences.laptopPort
        val pin = preferences.pin
        lifecycleScope.launch {
            val found = LaptopFinder.findNow(applicationContext, port, pin)
            if (found == null) {
                bridgeTest = BridgeTest.Failed(NOT_FOUND)
            } else {
                updateIp(found.ip)
                preferences.rememberLaptopHost(found.ip, found.host)
                bridgeTest = BridgeTest.Idle
                bridgeNote = "Found ${found.host} at ${found.ip}"
                connectRipple++
            }
        }
    }

    private fun copyText(label: String, text: String) {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    // -----------------------------------------------------------------------------------------
    // UI
    // -----------------------------------------------------------------------------------------

    @Composable
    private fun Dashboard() {
        val dash = LocalDashColors.current
        val scroll = rememberScrollState()
        val density = LocalDensity.current
        val scrimFadePx = remember(density) { with(density) { STATUS_SCRIM_FADE.toPx() } }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(dash.background),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = OmniSizes.barMaxWidth)
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .headerGlow(dash.glowA, dash.glowB)
                    .statusBarsPadding()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                    )
                    .padding(horizontal = OmniSpacing.s16)
                    .padding(top = OmniSpacing.s24, bottom = OmniSpacing.s24),
                verticalArrangement = Arrangement.spacedBy(OmniSpacing.s24),
            ) {
                // Omni Expressive: everything rises in, one block after another (first open only).
                EnterRise(0) { TitleBlock() }
                EnterRise(1) { HeroCard() }
                EnterRise(2) { Section("Setup") { Checklist() } }
                EnterRise(3) { Section("Trigger") { TriggerCard() } }
                EnterRise(4) { Section("Windows 11 Bridge") { BridgeCard() } }
                EnterRise(5) { Section("Fling") { GroupedCard { FlingSettingRow() } } }
                EnterRise(6) { Section("Snap to Laptop") { GroupedCard { SnapRows() } } }
                EnterRise(7) { Section("Handoff") { GroupedCard { HandoffSettingRow() } } }
                EnterRise(8) { Section("Ghost Keyboard") { GroupedCard { GhostSettingRow() } } }
                EnterRise(9) { Section("Payments") { GroupedCard { PaymentGuardRows(shortcutReady) } } }
                EnterRise(10) { Section("PC Unlock") { GroupedCard { PcUnlockSettingRows(); LaptopWidgetRow() } } }
            }
            // Behind the status bar: clear at the top (the glow shows through), the page colour
            // once scrolled, so text never runs under the clock. Read while drawing only.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.statusBars)
                    .drawBehind {
                        val shown = (scroll.value / scrimFadePx).coerceIn(0f, 1f)
                        if (shown > 0f) drawRect(dash.background.copy(alpha = shown))
                    },
            )
        }
    }

    /** First composition only: slides up 24.dp and fades in on a spring, 45 ms after the one before. */
    @Composable
    private fun EnterRise(index: Int, content: @Composable () -> Unit) {
        val reduced = LocalReducedMotion.current
        val density = LocalDensity.current
        val rise = remember(density) { with(density) { ENTER_RISE.toPx() } }
        val progress = remember { Animatable(if (reduced || entered) 1f else 0f) }
        LaunchedEffect(Unit) {
            if (progress.value >= 1f) return@LaunchedEffect
            delay(index * ENTER_STAGGER_MS)
            progress.animateTo(1f, spring(dampingRatio = ENTER_DAMPING, stiffness = ENTER_STIFFNESS))
            entered = true
        }
        Box(
            modifier = Modifier.graphicsLayer {
                val p = progress.value
                alpha = p.coerceIn(0f, 1f)
                translationY = (1f - p) * rise
            },
        ) {
            content()
        }
    }

    /** The header: the morphing Omni mark next to a big, heavy title. Tap the mark to morph it. */
    @Composable
    private fun TitleBlock() {
        val arrow = if (triggerKey == PreferencesManager.TRIGGER_VOLUME_UP) "↑" else "↓"
        val dash = LocalDashColors.current
        val haptics = LocalHapticFeedback.current
        var nudge by remember { mutableIntStateOf(0) }
        Row(
            modifier = Modifier.padding(horizontal = OmniSpacing.s4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MorphMark(
                // Light (Flex): the strong primary, so the shape holds on a light page.
                container = if (dash.light) dash.primary else dash.primaryContainer,
                pill = if (dash.light) dash.onPrimary else dash.onPrimaryContainer,
                dot = if (dash.light) dash.primary else dash.onPrimary,
                nudge = nudge,
                modifier = Modifier
                    .size(OmniSizes.headerMark)
                    .pressable(onClickLabel = "Change shape") {
                        haptics.tick()
                        nudge++
                    }
                    .clearAndSetSemantics { },
            )
            Spacer(Modifier.width(OmniSpacing.s16))
            Column(verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4)) {
                Text(text = "Omni-Bar", style = DashText.displayTitle)
                Text(
                    text = "Double-press volume $arrow anywhere",
                    style = DashText.body,
                    color = DashText.secondary,
                )
            }
        }
    }

    @Composable
    private fun HeroCard() {
        val haptics = LocalHapticFeedback.current
        val reduced = LocalReducedMotion.current
        val palette = rememberBarPalette(barStyle)
        val dash = LocalDashColors.current
        val gradient = remember(dash, palette.dark) { heroGradient(dash, palette.dark) }
        Column(
            verticalArrangement = Arrangement.spacedBy(OmniSpacing.s16),
        ) {
            // Live, non-interactive render of the real bar component in the selected style,
            // over a soft gradient made from the wallpaper accent colours.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(OmniShapes.hero)
                    .background(gradient)
                    .padding(OmniSpacing.s16),
            ) {
                ProvideBarPalette(palette) { HeroBar() }
            }
            AccentPillButton(
                text = "Launch Omni-Bar Preview",
                icon = Icons.Rounded.RocketLaunch,
                onClick = {
                    haptics.tick()
                    launchPreview()
                },
            )
            HeroNotice(reduced)
        }
    }

    @Composable
    private fun HeroBar() {
        OmniBarCard(
            input = OmniBarSample.input,
            onInputChange = {},
            onClear = {},
            onSubmit = {},
            preview = OmniBarSample.preview,
            onPreviewClick = null,
            chips = OmniBarSample.chips,
            onChipClick = null,
            onClose = null,
            interactive = false,
            focusRequester = null,
            elevated = false,
            translucent = false,
            showToolbar = false,
            modifier = Modifier.clearAndSetSemantics {
                contentDescription = "Preview of the Omni-Bar"
            },
        )
    }

    @Composable
    private fun HeroNotice(reduced: Boolean) {
        LaunchedEffect(notice) {
            if (notice != null) {
                delay(NOTICE_VISIBLE_MS)
                notice = null
            }
        }
        AnimatedVisibility(
            visible = notice != null,
            enter = if (reduced) fadeIn(OmniMotion.reducedFade()) else expandVertically(OmniMotion.SpringLayout) + fadeIn(),
            exit = if (reduced) fadeOut(OmniMotion.reducedFade()) else shrinkVertically(OmniMotion.SpringLayout) + fadeOut(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = DashText.warning,
                    modifier = Modifier.size(OmniSizes.iconSmall),
                )
                Spacer(Modifier.width(OmniSpacing.s8))
                Text(
                    text = notice.orEmpty(),
                    style = DashText.rowCaption,
                    color = DashText.warning,
                )
            }
        }
    }

    @Composable
    private fun Section(title: String, content: @Composable () -> Unit) {
        Column {
            SectionHeader(title)
            content()
        }
    }

    @Composable
    private fun Checklist() {
        val allReady = overlayReady && accessibilityReady && batteryReady && localNetworkReady
        val reduced = LocalReducedMotion.current
        GroupedCard {
            AnimatedContent(
                targetState = allReady,
                transitionSpec = {
                    val fade = if (reduced) OmniMotion.reducedFade<Float>() else OmniMotion.swapTween()
                    (fadeIn(fade) togetherWith fadeOut(fade)).using(
                        SizeTransform(clip = true) { _, _ -> if (reduced) snap() else OmniMotion.SpringLayout }
                    )
                },
                label = "checklist",
            ) { ready ->
                Column { ChecklistContent(allReady = ready) }
            }
        }
    }

    @Composable
    private fun ChecklistContent(allReady: Boolean) {
        if (allReady) {
            ChecklistRow(
                icon = Icons.Rounded.CheckCircle,
                title = "All set. Omni-Bar is ready.",
                caption = null,
                ready = true,
                showPill = false,
                onFix = null,
            )
        } else {
            ChecklistRow(
                icon = Icons.Rounded.Layers,
                title = "Display over other apps",
                caption = "Lets the bar float above any app.",
                ready = overlayReady,
                onFix = { openOverlaySettings() },
            )
            RowDivider()
            ChecklistRow(
                icon = Icons.Rounded.AccessibilityNew,
                title = "Omni-Bar Accessibility Service",
                caption = if (accessibilityReady) {
                    "Listening for the volume double-press."
                } else {
                    "Greyed out? Settings → Apps → Omni-Bar → ⋮ → Allow restricted settings."
                },
                ready = accessibilityReady,
                onFix = { openAccessibilitySettings() },
            )
            RowDivider()
            ChecklistRow(
                icon = Icons.Rounded.BatteryChargingFull,
                title = "Unrestricted battery",
                caption = "Keeps the trigger alive in the background.",
                ready = batteryReady,
                onFix = { openBatterySettings() },
            )
            RowDivider()
            ChecklistRow(
                icon = Icons.Rounded.Wifi,
                title = "Local network access",
                caption = "Lets Beam reach your laptop on Wi-Fi.",
                ready = localNetworkReady,
                onFix = { fixLocalNetwork() },
            )
        }
    }

    @Composable
    private fun ChecklistRow(
        icon: ImageVector,
        title: String,
        caption: String?,
        ready: Boolean,
        onFix: (() -> Unit)?,
        showPill: Boolean = true,
    ) {
        val haptics = LocalHapticFeedback.current
        val tappable = !ready && onFix != null
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (tappable) {
                        Modifier.pressable(onClickLabel = "Fix $title") {
                            haptics.tick()
                            onFix?.invoke()
                        }
                    } else {
                        Modifier
                    }
                )
                .heightIn(min = OmniSizes.touchTarget)
                .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(icon = icon, color = if (ready) OmniColors.success else OmniColors.warning)
            Spacer(Modifier.width(OmniSpacing.s8))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4),
            ) {
                Text(text = title, style = DashText.rowTitle)
                if (caption != null) {
                    Text(text = caption, style = DashText.rowCaption)
                }
            }
            if (showPill) {
                Spacer(Modifier.width(OmniSpacing.s12))
                StatusPill(ready = ready)
            }
        }
    }

    @Composable
    private fun TriggerCard() {
        val haptics = LocalHapticFeedback.current
        val selected = if (triggerKey == PreferencesManager.TRIGGER_VOLUME_UP) 1 else 0
        GroupedCard {
            Column(
                modifier = Modifier.padding(OmniSpacing.s16),
                verticalArrangement = Arrangement.spacedBy(OmniSpacing.s12),
            ) {
                SegmentedControl(
                    options = TriggerOptions,
                    selectedIndex = selected,
                    onSelect = { index ->
                        haptics.tick()
                        selectTrigger(
                            if (index == 1) PreferencesManager.TRIGGER_VOLUME_UP else PreferencesManager.TRIGGER_VOLUME_DOWN
                        )
                    },
                )
                Text(
                    text = "A single press still changes the volume.",
                    style = DashText.rowCaption,
                )
            }
            RowDivider()
            Column(
                modifier = Modifier.padding(OmniSpacing.s16),
                verticalArrangement = Arrangement.spacedBy(OmniSpacing.s12),
            ) {
                Text(text = "Bar style", style = DashText.rowTitle)
                SegmentedControl(
                    options = BarStyleOptions,
                    selectedIndex = BarStyleOrder.indexOf(barStyle).coerceAtLeast(0),
                    onSelect = { index ->
                        haptics.tick()
                        selectBarStyle(BarStyleOrder[index])
                    },
                )
                Text(
                    text = when (barStyle) {
                        BarStyle.Glass -> "Frosted glass tinted by your wallpaper. Follows light and dark mode."
                        BarStyle.Flex -> "Pixel-style: Google Sans Flex, tonal wallpaper colours, a springy pop. Follows light and dark mode."
                        BarStyle.Obsidian -> "The original solid dark bar."
                    },
                    style = DashText.rowCaption,
                )
            }
            RowDivider()
            EdgePillRow()
        }
    }

    @Composable
    private fun EdgePillRow() {
        val haptics = LocalHapticFeedback.current
        val caption = when {
            !edgePillEnabled -> "A thin handle on the right edge. Tap to open, drag to move."
            !overlayReady -> "Needs 'Display over other apps' to appear."
            !accessibilityReady -> "Appears once the accessibility service is on."
            else -> "Tap the handle to open. Drag it anywhere, out of your thumb's way; near an edge it snaps on."
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = edgePillEnabled,
                    interactionSource = null,
                    indication = null,
                    role = Role.Switch,
                ) { on ->
                    haptics.toggle(on)
                    setEdgePill(on)
                }
                .heightIn(min = OmniSizes.touchTarget)
                .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(icon = Icons.Rounded.TouchApp, color = OmniColors.accent)
            Spacer(Modifier.width(OmniSpacing.s8))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4),
            ) {
                Text(text = "Floating edge pill", style = DashText.rowTitle)
                Text(text = caption, style = DashText.rowCaption)
            }
            Spacer(Modifier.width(OmniSpacing.s12))
            OmniSwitch(checked = edgePillEnabled)
        }
    }

    @Composable
    private fun BridgeCard() {
        val haptics = LocalHapticFeedback.current
        val context = LocalContext.current
        val port = PcBridgeRules.parsePort(portText) ?: preferences.laptopPort
        val command = PcBridgeRules.installLine(pinText.ifEmpty { preferences.pin }, port)

        // One haptic per test outcome.
        LaunchedEffect(bridgeTest) {
            when (bridgeTest) {
                is BridgeTest.Ok -> haptics.confirm()
                is BridgeTest.Failed -> haptics.reject()
                else -> Unit
            }
        }
        LaunchedEffect(bridgeNote) {
            if (bridgeNote != null) {
                delay(NOTICE_VISIBLE_MS)
                bridgeNote = null
            }
        }

        GroupedCard {
            Column(
                modifier = Modifier.padding(OmniSpacing.s16),
                verticalArrangement = Arrangement.spacedBy(OmniSpacing.s12),
            ) {
                OmniTextField(
                    value = laptopIp,
                    onValueChange = ::updateIp,
                    label = "Laptop IP address",
                    keyboardType = KeyboardType.Uri,
                    placeholder = "192.168.1.23",
                    error = if (laptopIp.isNotBlank() && !PcBridgeRules.isValidIp(laptopIp)) "Looks wrong" else null,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(OmniSpacing.s12)) {
                    OmniTextField(
                        value = portText,
                        onValueChange = ::updatePort,
                        label = "Port",
                        keyboardType = KeyboardType.Number,
                        error = if (PcBridgeRules.parsePort(portText) == null) "1–65535" else null,
                        modifier = Modifier.weight(1f),
                    )
                    OmniTextField(
                        value = pinText,
                        onValueChange = ::updatePin,
                        label = "PIN",
                        keyboardType = KeyboardType.NumberPassword,
                        error = if (!PcBridgeRules.isValidPin(pinText)) "4 digits" else null,
                        modifier = Modifier.weight(1f),
                    )
                }

                Text(
                    text = "First time on a laptop, run this once there. After that the receiver starts by itself with Windows:",
                    style = DashText.rowCaption,
                )
                CommandBlock(command) {
                    haptics.confirm()
                    copyText("Omni-Bar command", command)
                    bridgeNote = "Command copied"
                }

                BridgeTestStatus()

                AccentPillButton(
                    text = "Test Beam to Windows 11",
                    onClick = {
                        haptics.tick()
                        testBeam()
                    },
                )
                Text(
                    text = "Laptop script v6 needed for Fling (toss and catch), v5 for Snap to Laptop. " +
                        "After updating the app, copy the script to the laptop again, then click its icon › Restart.",
                    style = DashText.rowCaption,
                )
                SecondaryPillButton(
                    text = "Find my laptop",
                    icon = Icons.Rounded.TravelExplore,
                    onClick = {
                        haptics.tick()
                        findLaptop()
                    },
                )
                SecondaryPillButton(
                    text = "Copy Windows Script",
                    icon = Icons.Rounded.ContentCopy,
                    onClick = {
                        if (PcScriptProvider.copy(context)) {
                            haptics.confirm()
                            bridgeNote = "Script copied"
                        } else {
                            haptics.reject()
                            bridgeNote = "Couldn't copy the script"
                        }
                    },
                )
                SecondaryPillButton(
                    text = "Share Script",
                    icon = Icons.Rounded.Share,
                    onClick = {
                        haptics.tick()
                        if (!PcScriptProvider.share(context)) bridgeNote = "Couldn't share the script"
                    },
                )
                BridgeNote()
            }
            RowDivider()
            SetupHelp()
        }
    }

    @Composable
    private fun CommandBlock(command: String, onCopy: () -> Unit) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(OmniShapes.field)
                .background(LocalDashColors.current.field)
                .padding(start = OmniSpacing.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = command,
                style = DashText.mono,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = OmniSpacing.s12),
            )
            Box(
                modifier = Modifier
                    .size(OmniSizes.touchTarget)
                    .pressable(onClickLabel = "Copy command", onClick = onCopy),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy command",
                    tint = DashText.secondary,
                    modifier = Modifier.size(OmniSizes.iconSmall),
                )
            }
        }
    }

    @Composable
    private fun BridgeTestStatus() {
        val reduced = LocalReducedMotion.current
        AnimatedContent(
            targetState = bridgeTest,
            transitionSpec = {
                val fade = if (reduced) OmniMotion.reducedFade<Float>() else OmniMotion.swapTween()
                (fadeIn(fade) togetherWith fadeOut(fade)).using(
                    SizeTransform(clip = false) { _, _ -> if (reduced) snap() else OmniMotion.SpringLayout }
                )
            },
            contentKey = { it::class },
            label = "bridgeTest",
        ) { test ->
            when (test) {
                BridgeTest.Idle -> Spacer(Modifier)
                BridgeTest.Searching -> Row(verticalAlignment = Alignment.CenterVertically) {
                    MorphLoader(
                        color = LocalDashColors.current.primary,
                        modifier = Modifier.size(OmniSizes.loaderDashboard),
                    )
                    Spacer(Modifier.width(OmniSpacing.s8))
                    Text(text = "Looking for your laptop on this network…", style = DashText.rowCaption)
                }
                BridgeTest.Running -> Row(verticalAlignment = Alignment.CenterVertically) {
                    MorphLoader(
                        color = LocalDashColors.current.primary,
                        modifier = Modifier.size(OmniSizes.loaderDashboard),
                    )
                    Spacer(Modifier.width(OmniSpacing.s8))
                    Text(text = "Testing connection…", style = DashText.rowCaption)
                }
                is BridgeTest.Ok -> FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(OmniSpacing.s8),
                    verticalArrangement = Arrangement.spacedBy(OmniSpacing.s8),
                ) {
                    StatusPill(ready = true, readyText = "Connected · ${test.host}")
                    // Script version (from the receiver's Server header): /pull and /cmd need v2, pictures v5.
                    StatusPill(
                        ready = test.scriptVersion >= SnapRules.PICTURES_SCRIPT_VERSION,
                        readyText = "v${test.scriptVersion} · pictures",
                        notReadyText = if (test.scriptVersion >= PcBridgeRules.PULL_SCRIPT_VERSION) {
                            "Update the script for pictures"
                        } else {
                            "Old script, update it"
                        },
                    )
                }
                is BridgeTest.Failed -> StatusPill(ready = false, notReadyText = test.message)
            }
        }
    }

    @Composable
    private fun BridgeNote() {
        val reduced = LocalReducedMotion.current
        AnimatedVisibility(
            visible = bridgeNote != null,
            enter = if (reduced) fadeIn(OmniMotion.reducedFade()) else expandVertically(OmniMotion.SpringLayout) + fadeIn(),
            exit = if (reduced) fadeOut(OmniMotion.reducedFade()) else shrinkVertically(OmniMotion.SpringLayout) + fadeOut(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = DashText.success,
                    modifier = Modifier.size(OmniSizes.iconSmall),
                )
                Spacer(Modifier.width(OmniSpacing.s8))
                Text(text = bridgeNote.orEmpty(), style = DashText.rowCaption, color = DashText.success)
            }
        }
    }

    @Composable
    private fun SetupHelp() {
        val haptics = LocalHapticFeedback.current
        val reduced = LocalReducedMotion.current
        val rotation by animateFloatAsState(
            targetValue = if (setupExpanded) HALF_TURN_DEGREES else 0f,
            animationSpec = if (reduced) snap() else OmniMotion.SpringPress,
            label = "setupChevron",
        )
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressable(onClickLabel = if (setupExpanded) "Hide setup steps" else "Show setup steps") {
                        haptics.tick()
                        setupExpanded = !setupExpanded
                    }
                    .heightIn(min = OmniSizes.touchTarget)
                    .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconTile(icon = Icons.AutoMirrored.Rounded.HelpOutline, color = OmniColors.accent)
                Spacer(Modifier.width(OmniSpacing.s8))
                Text(text = "How to set up", style = DashText.rowTitle, modifier = Modifier.weight(1f))
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = DashText.secondary,
                    modifier = Modifier
                        .size(OmniSizes.icon)
                        .graphicsLayer { rotationZ = rotation },
                )
            }
            AnimatedVisibility(
                visible = setupExpanded,
                enter = if (reduced) fadeIn(OmniMotion.reducedFade()) else expandVertically(OmniMotion.SpringLayout) + fadeIn(),
                exit = if (reduced) fadeOut(OmniMotion.reducedFade()) else shrinkVertically(OmniMotion.SpringLayout) + fadeOut(),
            ) {
                Column(
                    modifier = Modifier.padding(
                        start = OmniSizes.rowDividerInset,
                        end = OmniSpacing.s16,
                        bottom = OmniSpacing.s16,
                    ),
                    verticalArrangement = Arrangement.spacedBy(OmniSpacing.s8),
                ) {
                    SetupSteps.forEachIndexed { index, step ->
                        Text(text = "${index + 1}) $step", style = DashText.rowCaption)
                    }
                }
            }
        }
    }

    /** Snap to Laptop: how it works, and a photo right now. */
    @Composable
    private fun SnapRows() {
        val haptics = LocalHapticFeedback.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = OmniSizes.touchTarget)
                .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(icon = Icons.Rounded.Image, color = OmniColors.accent)
            Spacer(Modifier.width(OmniSpacing.s8))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4),
            ) {
                Text(text = "Pictures both ways", style = DashText.rowTitle)
                Text(
                    text = "Share any picture → \"Snap to laptop\", or type \"snap\" in the bar: it lands on the " +
                        "laptop's clipboard (Ctrl+V). Copy or snip one on the laptop (Win + Shift + S) and tap From PC: " +
                        "it's saved in Photos and copied. Laptop script v5.",
                    style = DashText.rowCaption,
                )
            }
        }
        RowDivider()
        Column(modifier = Modifier.padding(OmniSpacing.s16)) {
            SecondaryPillButton(
                text = "Snap a photo now",
                icon = Icons.Rounded.PhotoCamera,
                onClick = {
                    haptics.tick()
                    // The Snap screen explains any problem (no laptop IP, no LAN permission) itself.
                    if (!SnapActivity.launch(this@MainActivity, SnapMode.Camera)) notice = SnapRules.NO_CAMERA
                },
            )
        }
    }
}

private const val HALF_TURN_DEGREES = 180f
