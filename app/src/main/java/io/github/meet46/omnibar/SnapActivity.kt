package io.github.meet46.omnibar

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Size
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.meet46.omnibar.ui.components.MorphLoader
import io.github.meet46.omnibar.ui.components.PopIn
import io.github.meet46.omnibar.ui.components.confirm
import io.github.meet46.omnibar.ui.components.pressable
import io.github.meet46.omnibar.ui.components.reject
import io.github.meet46.omnibar.ui.theme.DashColors
import io.github.meet46.omnibar.ui.theme.LocalDashColors
import io.github.meet46.omnibar.ui.theme.OmniBarTheme
import io.github.meet46.omnibar.ui.theme.OmniColors
import io.github.meet46.omnibar.ui.theme.OmniSizes
import io.github.meet46.omnibar.ui.theme.OmniSpacing
import io.github.meet46.omnibar.ui.theme.OmniType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where Snap to Laptop takes the picture from (the bar's "snap" and its chips). */
enum class SnapMode { Camera, Photos }

/** The pill's state. */
private sealed interface SnapState {
    data object Idle : SnapState
    data class Sending(val target: String) : SnapState
    data object Done : SnapState
    data class Failed(val message: String, val canRetry: Boolean) : SnapState
}

/**
 * Snap to Laptop: takes a photo (camera), a picked photo, or a
 * picture shared to "Snap to laptop", sends it to the laptop's clipboard, and shows the progress
 * in a small pill at the bottom over the app below. Transparent; tap outside to close (a send
 * that's still running then reports with a Toast: nothing of ours is on screen any more).
 */
class SnapActivity : ComponentActivity() {

    private var snap by mutableStateOf<SnapState>(SnapState.Idle)
    private var thumbnail by mutableStateOf<ImageBitmap?>(null)
    private var lastUri: Uri? = null

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        if (saved) send(SnapImages.cameraUri(this)) else close()
    }

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) send(uri) else close()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OmniBarTheme {
                val dash = remember { DashColors.wallpaper(this) }
                CompositionLocalProvider(LocalDashColors provides dash) { SnapPill() }
            }
        }
        // After a process restart the camera / picker result arrives through the callbacks.
        if (savedInstanceState == null) start()
    }

    private fun start() {
        problem(this)?.let {
            snap = SnapState.Failed(it, canRetry = false)
            return
        }
        if (intent?.action == Intent.ACTION_SEND) {
            val shared = sharedUri(intent)
            if (shared == null) snap = SnapState.Failed(SnapRules.NOT_A_PICTURE, canRetry = false) else send(shared)
            return
        }
        try {
            when (intent?.getStringExtra(EXTRA_MODE)) {
                SnapMode.Photos.name -> pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                else -> takePicture.launch(SnapImages.cameraUri(this))
            }
        } catch (_: ActivityNotFoundException) {
            snap = SnapState.Failed(SnapRules.NO_CAMERA, canRetry = false)
        }
    }

    private fun sharedUri(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    /** Reads, shrinks and sends the picture in the app-level scope (it finishes even if the pill is closed). */
    private fun send(uri: Uri) {
        lastUri = uri
        val app = applicationContext
        val prefs = PreferencesManager(app)
        val ip = prefs.laptopIp.trim()
        snap = SnapState.Sending(prefs.laptopName(ip))
        PcBridgeClient.appScope.launch {
            if (thumbnail == null) {
                val thumb = try {
                    app.contentResolver.loadThumbnail(uri, Size(THUMB_PX, THUMB_PX), null).asImageBitmap()
                } catch (_: Exception) {
                    null
                }
                withContext(Dispatchers.Main) { thumbnail = thumb }
            }
            val result = SnapImages.prepare(app, uri).fold(
                onSuccess = { PcBridgeClient.sendPicture(app, ip, prefs.laptopPort, prefs.pin, it) },
                onFailure = { Result.failure(it) },
            )
            withContext(Dispatchers.Main) { deliver(result) }
        }
    }

    private fun deliver(result: Result<Unit>) {
        if (isFinishing || isDestroyed) {
            // The pill was closed meanwhile: nothing of ours is on screen, so a Toast is fine.
            val message = result.fold({ SnapRules.SENT }, { it.beamMessage })
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
            return
        }
        snap = result.fold(
            onSuccess = { SnapState.Done },
            onFailure = { SnapState.Failed(it.beamMessage, canRetry = !it.isSoftBeamFailure) },
        )
    }

    private fun close() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    @Composable
    private fun SnapPill() {
        val haptics = LocalHapticFeedback.current
        val dash = LocalDashColors.current
        val shown = snap
        LaunchedEffect(shown) {
            when (shown) {
                SnapState.Done -> {
                    haptics.confirm()
                    delay(DONE_VISIBLE_MS)
                    close()
                }
                is SnapState.Failed -> haptics.reject()
                else -> Unit
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            AnimatedVisibility(
                visible = shown != SnapState.Idle,
                enter = fadeIn() + slideInVertically(spring(dampingRatio = 0.75f, stiffness = 380f)) { it / 2 },
            ) {
                Row(
                    modifier = Modifier
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s24)
                        .widthIn(max = OmniSizes.barMaxWidth)
                        .fillMaxWidth()
                        .heightIn(min = PILL_MIN_HEIGHT)
                        .shadow(PILL_ELEVATION, PillShape)
                        .clip(PillShape)
                        .background(dash.card)
                        // Taps on the pill don't close it.
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                        .padding(horizontal = OmniSpacing.s12, vertical = OmniSpacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Thumbnail()
                    Spacer(Modifier.width(OmniSpacing.s12))
                    PillText(shown, Modifier.weight(1f))
                    Spacer(Modifier.width(OmniSpacing.s8))
                    PillEnd(shown)
                }
            }
        }
    }

    @Composable
    private fun Thumbnail() {
        val dash = LocalDashColors.current
        val image = thumbnail
        Box(
            modifier = Modifier
                .size(THUMB_SIZE)
                .clip(ThumbShape)
                .background(dash.field),
            contentAlignment = Alignment.Center,
        ) {
            if (image != null) {
                Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Rounded.Image, contentDescription = null, tint = OmniColors.textSecondary, modifier = Modifier.size(OmniSizes.icon))
            }
        }
    }

    @Composable
    private fun PillText(shown: SnapState, modifier: Modifier) {
        val (title, caption) = when (shown) {
            SnapState.Idle -> "" to ""
            is SnapState.Sending -> SENDING_TITLE to "to ${shown.target}…"
            SnapState.Done -> DONE_TITLE to DONE_CAPTION
            is SnapState.Failed -> shown.message to ""
        }
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = OmniType.rowTitle,
                color = if (shown is SnapState.Failed) OmniColors.warning else OmniColors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (caption.isNotEmpty()) {
                Text(text = caption, style = OmniType.rowCaption, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    private fun PillEnd(shown: SnapState) {
        val dash = LocalDashColors.current
        when (shown) {
            is SnapState.Sending -> MorphLoader(color = dash.primary, modifier = Modifier.size(OmniSizes.loaderDashboard))
            SnapState.Done -> PopIn {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = OmniColors.success, modifier = Modifier.size(DONE_ICON))
            }
            is SnapState.Failed -> {
                val uri = lastUri
                if (shown.canRetry && uri != null) {
                    PillButton(RETRY) { send(uri) }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = OmniColors.warning, modifier = Modifier.size(OmniSizes.iconSmall))
                        Spacer(Modifier.width(OmniSpacing.s8))
                        PillButton(CLOSE) { close() }
                    }
                }
            }
            SnapState.Idle -> Unit
        }
    }

    @Composable
    private fun PillButton(label: String, onClick: () -> Unit) {
        val dash = LocalDashColors.current
        Box(
            modifier = Modifier
                .heightIn(min = OmniSizes.touchTarget)
                .pressable(onClickLabel = label, onClick = onClick)
                .clip(RoundedCornerShape(50))
                .background(dash.secondaryContainer)
                .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s8),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = label, style = OmniType.buttonSecondary, color = dash.onSecondaryContainer)
        }
    }

    companion object {
        private const val EXTRA_MODE = "io.github.meet46.omnibar.SNAP_MODE"
        private const val THUMB_PX = 144
        private const val DONE_VISIBLE_MS = 1800L
        private const val SENDING_TITLE = "Sending picture"
        private const val DONE_TITLE = "On your laptop's clipboard"
        private const val DONE_CAPTION = "Press Ctrl+V to paste · also in Pictures › Omni-Bar"
        private const val RETRY = "Retry"
        private const val CLOSE = "Close"
        private val PILL_MIN_HEIGHT = 72.dp
        private val PILL_ELEVATION = 12.dp
        private val PillShape = RoundedCornerShape(28.dp)
        private val THUMB_SIZE = 48.dp
        private val ThumbShape = RoundedCornerShape(14.dp)
        private val DONE_ICON = 26.dp

        /** Why a snap can't be sent now (checked before the camera opens), or null. */
        fun problem(context: Context): String? = when {
            PreferencesManager(context).laptopIp.isBlank() -> PcBridgeRules.NOT_SET_UP
            !LocalNetworkAccess.granted(context) -> LocalNetworkAccess.NOT_GRANTED
            else -> null
        }

        /** Opens the camera (or the photo picker) for a snap; false if it couldn't start. */
        fun launch(context: Context, mode: SnapMode): Boolean = try {
            context.startActivity(
                Intent(context, SnapActivity::class.java)
                    .putExtra(EXTRA_MODE, mode.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            )
            true
        } catch (_: Exception) {
            false
        }
    }
}
