package io.github.meet46.omnibar

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/** Intents launched from the bar. All use FLAG_ACTIVITY_NEW_TASK and never throw. */
object SystemActions {

    /** Opens https://wa.me/<digits> app-first (WhatsApp itself when it's installed). */
    fun openWhatsApp(context: Context, digits: String): Boolean =
        openLink(context, "https://wa.me/$digits")

    /**
     * Opens a web link app-first: an app that handles it (YouTube, Amazon, WhatsApp …) gets
     * it directly, or the system's chooser if several do. If no app does, it opens normally,
     * so it goes to the default browser; no browser is ever picked by us. Returns false if
     * nothing at all can open it.
     */
    fun openLink(context: Context, url: String): Boolean {
        val uri = Uri.parse(url)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appOnly = Intent(Intent.ACTION_VIEW, uri)
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER)
            try {
                context.startActivity(appOnly.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: ActivityNotFoundException) {
                // No app handles this link (or only browsers do): open it normally below.
            } catch (_: SecurityException) {
                // Same: let the normal open decide.
            }
        }
        return start(context, Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
    }

    /** Internet connectivity panel, falling back to Wi-Fi settings. */
    fun openInternetPanel(context: Context): Boolean =
        start(context, Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)) ||
            start(context, Intent(Settings.ACTION_WIFI_SETTINGS))

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
