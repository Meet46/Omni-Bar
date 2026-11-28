package io.github.meet46.omnibar

import io.github.meet46.omnibar.ui.theme.DashText
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import io.github.meet46.omnibar.ui.components.IconTile
import io.github.meet46.omnibar.ui.components.OmniSwitch
import io.github.meet46.omnibar.ui.components.toggle
import io.github.meet46.omnibar.ui.theme.OmniColors
import io.github.meet46.omnibar.ui.theme.OmniSizes
import io.github.meet46.omnibar.ui.theme.OmniSpacing
import io.github.meet46.omnibar.ui.theme.OmniType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Open on laptop" in the share sheet (Handoff). No UI: it reads the shared text, hands the
 * request to the app-level scope (so it finishes after this activity is gone) and finishes
 * at once. A link opens in the laptop's browser; other text goes to its clipboard. Toasts
 * report the result: the bar isn't on screen during a share.
 */
class HandoffShareActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            if (Handoff.isEnabled(this) && intent?.action == Intent.ACTION_SEND) Handoff.deliver(this, intent)
        } finally {
            finish()
        }
    }
}

/** Handoff's setting and its share path. Off: no share target, no chip, nothing runs. */
object Handoff {

    private const val KEY_ENABLED = "handoff_enabled"
    private const val OPENED = "Opened on laptop"
    private const val SENT = "Sent to laptop clipboard"
    private const val NOTHING = "Nothing to open on laptop"

    fun isEnabled(context: Context): Boolean = PreferencesManager(context).prefs.getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        PreferencesManager(context).prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        syncShareTarget(context)
    }

    /** The share-sheet entry exists only while Handoff is on. */
    fun syncShareTarget(context: Context) {
        val state = if (isEnabled(context)) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        val component = ComponentName(context, HandoffShareActivity::class.java)
        try {
            if (context.packageManager.getComponentEnabledSetting(component) != state) {
                context.packageManager.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
            }
        } catch (_: Exception) {
            // The share path also checks the setting itself, so a failed update is harmless.
        }
    }

    /** Sends what [intent] shares to the laptop (see [HandoffShareActivity]). */
    fun deliver(activity: Activity, intent: Intent) {
        val app = activity.applicationContext
        val share = HandoffLinks.parseShare(
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
            intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString(),
        )
        if (share == HandoffShare.Empty) {
            toast(app, NOTHING)
            return
        }
        if (!LocalNetworkAccess.granted(app)) {
            // The dashboard asks for the permission.
            openDashboard(activity)
            toast(app, LocalNetworkAccess.NOT_GRANTED)
            return
        }
        val preferences = PreferencesManager(app)
        val ip = preferences.laptopIp.trim()
        if (ip.isEmpty()) {
            openDashboard(activity)
            toast(app, PcBridgeRules.NOT_SET_UP)
            return
        }
        val port = preferences.laptopPort
        val pin = preferences.pin
        PcBridgeClient.appScope.launch {
            val result: Result<String> = when (share) {
                is HandoffShare.Open -> PcBridgeClient.command(app, ip, port, pin, LaptopCommand.OPEN, share.url).map { OPENED }
                is HandoffShare.Send -> PcBridgeClient.send(app, ip, port, pin, share.text).map { SENT }
                HandoffShare.Empty -> Result.success(NOTHING)
            }
            // The client's own messages for a wrong PIN, an unreachable PC or an old script.
            val message = result.fold(onSuccess = { it }, onFailure = { it.beamMessage })
            withContext(Dispatchers.Main) { toast(app, message) }
        }
    }

    private fun openDashboard(activity: Activity) {
        try {
            activity.startActivity(Intent(activity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    private fun toast(context: Context, message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
}

/** Dashboard row: "Handoff: open links on laptop" with its switch (Windows 11 Bridge area). */
@Composable
fun HandoffSettingRow() {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var enabled by remember { mutableStateOf(Handoff.isEnabled(context)) }
    // Keeps the share-sheet entry in step with the setting (e.g. after app data was cleared).
    LaunchedEffect(Unit) { Handoff.syncShareTarget(context) }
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
                Handoff.setEnabled(context, on)
                enabled = on
            }
            .heightIn(min = OmniSizes.touchTarget)
            .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon = Icons.Rounded.Laptop, color = OmniColors.accent)
        Spacer(Modifier.width(OmniSpacing.s8))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4),
        ) {
            Text(text = "Handoff: open links on laptop", style = DashText.rowTitle)
            Text(
                text = if (enabled) {
                    "Share a link to “Open on laptop”, or tap “Continue on laptop” in the bar on a browser page."
                } else {
                    "Off: no share target and no chip."
                },
                style = DashText.rowCaption,
            )
        }
        Spacer(Modifier.width(OmniSpacing.s12))
        OmniSwitch(checked = enabled)
    }
}
