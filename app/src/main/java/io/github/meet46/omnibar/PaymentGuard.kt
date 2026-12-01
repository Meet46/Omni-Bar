package io.github.meet46.omnibar

import io.github.meet46.omnibar.ui.theme.DashText
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CurrencyRupee
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import io.github.meet46.omnibar.ui.components.RowDivider
import io.github.meet46.omnibar.ui.components.pressable
import io.github.meet46.omnibar.ui.components.tick
import io.github.meet46.omnibar.ui.components.toggle
import io.github.meet46.omnibar.ui.theme.OmniColors
import io.github.meet46.omnibar.ui.theme.OmniSizes
import io.github.meet46.omnibar.ui.theme.OmniSpacing
import io.github.meet46.omnibar.ui.theme.OmniType

/**
 * UPI apps refuse payments while a downloaded app's accessibility service is on (Google Pay:
 * "Payments blocked. Some apps have permission to make payments…"); turning it off unblocks
 * them at once. So when one of them opens, Omni-Bar turns its own accessibility off
 * ([android.accessibilityservice.AccessibilityService.disableSelf]) and says how to turn it
 * back on after paying. Nothing is hidden from the payment app: Omni-Bar is simply off.
 * Setting `payment_pause_enabled` (default on), dashboard section "Payments".
 */
object PaymentGuard {

    private const val KEY_ENABLED = "payment_pause_enabled"

    /** UPI apps → the name used in the message. */
    private val PAYMENT_APPS = mapOf(
        "com.google.android.apps.nbu.paisa.user" to "Google Pay",
        "com.phonepe.app" to "PhonePe",
        "net.one97.paytm" to "Paytm",
        "in.org.npci.upiapp" to "BHIM",
        "com.dreamplug.androidapp" to "CRED",
        "com.mobikwik_new" to "MobiKwik",
        "com.freecharge.android" to "Freecharge",
    )

    /** The payment app's name if [packageName] is one, else null. */
    fun appName(packageName: CharSequence?): String? = packageName?.toString()?.let { PAYMENT_APPS[it] }

    /** Where tapping an app's name opens it: the "Open with" chooser (the home screen is looked up). */
    private val CHOOSER_PACKAGES = setOf("android", "com.android.intentresolver")

    /**
     * Earlier than [appName]: newer payment apps check for accessibility services the moment
     * they start, before their window shows, and then keep refusing. So a tap that is about to
     * open one (its icon on the home screen or in recents, its entry in "Open with") turns
     * Omni-Bar off first. [labels]: installed name (as shown under the icon) → message name.
     * Pure: returns the payment app's name, or null.
     */
    fun tappedApp(tapPackage: String?, texts: List<String>, homePackage: String?, labels: Map<String, String>): String? {
        if (tapPackage == null || (tapPackage != homePackage && tapPackage !in CHOOSER_PACKAGES)) return null
        for (raw in texts) {
            val text = raw.trim()
            for ((label, name) in labels) {
                if (text.equals(label, ignoreCase = true)) return name
                // Recents / accessibility names add details after the app name.
                if (text.length > label.length && text.startsWith(label, ignoreCase = true) && !text[label.length].isLetterOrDigit()) {
                    return name
                }
            }
        }
        return null
    }

    /** Names the installed payment apps show under their icons (and their usual names) → message name. */
    fun installedLabels(context: Context): Map<String, String> {
        val labels = mutableMapOf<String, String>()
        for ((pkg, name) in PAYMENT_APPS) {
            labels[name] = name
            try {
                val info = context.packageManager.getApplicationInfo(pkg, 0)
                labels[context.packageManager.getApplicationLabel(info).toString()] = name
            } catch (_: Exception) {
                // Not installed (or not visible): its usual name still counts.
            }
        }
        // Google Pay's icon now says "GPay".
        labels["GPay"] = PAYMENT_APPS.getValue("com.google.android.apps.nbu.paisa.user")
        return labels
    }

    fun isEnabled(context: Context): Boolean = PreferencesManager(context).prefs.getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        PreferencesManager(context).prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /** Toast when Omni-Bar turns itself off for [app]. */
    fun pausedMessage(app: String): String =
        "Omni-Bar turned off so $app can take payments. Turn it back on after paying: hold both volume keys, or open Omni-Bar."

    /**
     * The Accessibility list: Omni-Bar's own page there has "Omni-Bar shortcut" (hold both
     * volume keys to turn it on and off). Apps may not open that page directly.
     */
    /**
     * Holding both volume keys turns Omni-Bar on and off (Android's accessibility shortcut
     * points at it). After a reinstall it can point at something else (TalkBack, or an
     * Omni-Bar that's gone), so the dashboard shows whether it's set up.
     */
    fun shortcutReady(context: Context): Boolean {
        val targets = try {
            Settings.Secure.getString(context.contentResolver, SHORTCUT_TARGETS)
        } catch (_: Exception) {
            null
        } ?: return false
        val mine = android.content.ComponentName(context, OmniAccessibilityService::class.java)
        return targets.split(':').any { android.content.ComponentName.unflattenFromString(it.trim()) == mine }
    }

    /** Settings.Secure.ACCESSIBILITY_SHORTCUT_TARGET_SERVICE (hidden in the SDK): the volume-keys shortcut's apps. */
    private const val SHORTCUT_TARGETS = "accessibility_shortcut_target_service"

    fun openShortcutSettings(context: Context) {
        try {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            // No Settings app to open: nothing else to try.
        }
    }
}

/** Dashboard "Payments": the auto-pause switch and the volume-keys shortcut setup. */
@Composable
fun PaymentGuardRows(shortcutReady: Boolean) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var enabled by remember { mutableStateOf(PaymentGuard.isEnabled(context)) }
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
                PaymentGuard.setEnabled(context, on)
                enabled = on
            }
            .heightIn(min = OmniSizes.touchTarget)
            .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon = Icons.Rounded.CurrencyRupee, color = OmniColors.success)
        Spacer(Modifier.width(OmniSpacing.s8))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4)) {
            Text(text = "Turn off for payment apps", style = DashText.rowTitle)
            Text(
                text = if (enabled) {
                    "Google Pay, PhonePe, Paytm, BHIM and CRED block payments while Omni-Bar is on, so it turns itself off when one opens."
                } else {
                    "Off: switch Omni-Bar off yourself before paying, or the payment is blocked."
                },
                style = DashText.rowCaption,
            )
        }
        Spacer(Modifier.width(OmniSpacing.s12))
        OmniSwitch(checked = enabled)
    }
    RowDivider()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(onClickLabel = "Set up the volume-keys shortcut") {
                haptics.tick()
                PaymentGuard.openShortcutSettings(context)
            }
            .heightIn(min = OmniSizes.touchTarget)
            .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon = Icons.AutoMirrored.Rounded.VolumeUp, color = OmniColors.accent)
        Spacer(Modifier.width(OmniSpacing.s8))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4)) {
            Text(text = "Turn back on with the volume keys", style = DashText.rowTitle)
            Text(
                text = if (shortcutReady) {
                    "After paying, hold both volume keys for 3 s and Omni-Bar is back on."
                } else {
                    "Tap, open Omni-Bar, turn on “Omni-Bar shortcut” (hold volume keys). Until then, holding them may start something else, like TalkBack."
                },
                style = DashText.rowCaption,
            )
        }
        Spacer(Modifier.width(OmniSpacing.s12))
        io.github.meet46.omnibar.ui.components.StatusPill(ready = shortcutReady)
    }
}
