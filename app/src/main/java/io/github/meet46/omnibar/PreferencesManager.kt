package io.github.meet46.omnibar

import android.content.Context
import android.content.SharedPreferences
import io.github.meet46.omnibar.ui.theme.BarStyle
import org.json.JSONArray
import java.security.SecureRandom

class PreferencesManager(context: Context) {

    val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        if (prefs.getString(KEY_PIN, null).isNullOrEmpty()) {
            prefs.edit().putString(KEY_PIN, generatePin()).apply()
        }
    }

    var triggerKey: String
        get() {
            val value = prefs.getString(KEY_TRIGGER, TRIGGER_VOLUME_DOWN)
            return if (value == TRIGGER_VOLUME_UP) TRIGGER_VOLUME_UP else TRIGGER_VOLUME_DOWN
        }
        set(value) {
            val safe = if (value == TRIGGER_VOLUME_UP) TRIGGER_VOLUME_UP else TRIGGER_VOLUME_DOWN
            prefs.edit().putString(KEY_TRIGGER, safe).apply()
        }

    var edgePillEnabled: Boolean
        get() = prefs.getBoolean(KEY_EDGE_PILL_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_EDGE_PILL_ENABLED, value).apply()

    var edgePillY: Int
        get() = prefs.getInt(KEY_EDGE_PILL_Y, DEFAULT_EDGE_PILL_Y)
        set(value) = prefs.edit().putInt(KEY_EDGE_PILL_Y, value).apply()

    /** The edge pill's x from the screen's left edge; [EDGE_PILL_RIGHT] = on the right edge (the default). */
    var edgePillX: Int
        get() = prefs.getInt(KEY_EDGE_PILL_X, EDGE_PILL_RIGHT)
        set(value) = prefs.edit().putInt(KEY_EDGE_PILL_X, value).apply()

    var laptopIp: String
        get() = (prefs.getString(KEY_LAPTOP_IP, "") ?: "").trim()
        set(value) = prefs.edit().putString(KEY_LAPTOP_IP, value.trim()).apply()

    var laptopPort: Int
        get() = prefs.getInt(KEY_LAPTOP_PORT, DEFAULT_PORT)
        set(value) = prefs.edit().putInt(KEY_LAPTOP_PORT, value).apply()

    var pin: String
        get() = prefs.getString(KEY_PIN, null)?.trim()?.takeIf { it.isNotEmpty() } ?: generatePin().also {
            prefs.edit().putString(KEY_PIN, it).apply()
        }
        set(value) = prefs.edit().putString(KEY_PIN, value.trim()).apply()

    /** Host name from the last successful Test Beam, and the IP it answered on. */
    fun rememberLaptopHost(ip: String, host: String) {
        prefs.edit().putString(KEY_LAPTOP_HOST, host.trim()).putString(KEY_LAPTOP_HOST_IP, ip.trim()).apply()
    }

    /** The laptop's host name if it was seen at [ip], else [ip] itself (for "Getting from …"). */
    fun laptopName(ip: String): String {
        val host = prefs.getString(KEY_LAPTOP_HOST, null)?.trim().orEmpty()
        return if (host.isNotEmpty() && prefs.getString(KEY_LAPTOP_HOST_IP, null) == ip.trim()) host else ip.trim()
    }

    /** Bar style: Glass (default) or Obsidian. */
    var barStyle: BarStyle
        get() = when (prefs.getString(KEY_BAR_STYLE, null)) {
            BAR_STYLE_OBSIDIAN -> BarStyle.Obsidian
            BAR_STYLE_FLEX -> BarStyle.Flex
            else -> BarStyle.Glass
        }
        set(value) = prefs.edit()
            .putString(
                KEY_BAR_STYLE,
                when (value) {
                    BarStyle.Obsidian -> BAR_STYLE_OBSIDIAN
                    BarStyle.Flex -> BAR_STYLE_FLEX
                    BarStyle.Glass -> BAR_STYLE_GLASS
                },
            )
            .apply()

    /** The local network permission prompt was shown at least once (to detect "don't ask again"). */
    var localNetworkAsked: Boolean
        get() = prefs.getBoolean(KEY_LOCAL_NETWORK_ASKED, false)
        set(value) = prefs.edit().putBoolean(KEY_LOCAL_NETWORK_ASKED, value).apply()

    /** Set automatically when opening with full blur dropped frames on this device. */
    var reducedBlur: Boolean
        get() = prefs.getBoolean(KEY_REDUCED_BLUR, false)
        set(value) = prefs.edit().putBoolean(KEY_REDUCED_BLUR, value).apply()

    var history: List<String>
        get() {
            val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
            return try {
                val array = JSONArray(raw)
                List(array.length()) { index -> array.optString(index) }.filter { it.isNotEmpty() }
            } catch (e: Exception) {
                emptyList()
            }
        }
        set(value) {
            val array = JSONArray()
            value.forEach { array.put(it) }
            prefs.edit().putString(KEY_HISTORY, array.toString()).apply()
        }

    companion object {
        const val PREFS_NAME = "omnibar_prefs"

        const val TRIGGER_VOLUME_DOWN = "VOLUME_DOWN"
        const val TRIGGER_VOLUME_UP = "VOLUME_UP"

        const val KEY_TRIGGER = "trigger_key"
        const val KEY_EDGE_PILL_ENABLED = "edge_pill_enabled"
        const val KEY_EDGE_PILL_Y = "edge_pill_y"
        const val KEY_EDGE_PILL_X = "edge_pill_x"
        /** [edgePillX] for "on the right edge" (kept there whatever the screen width). */
        const val EDGE_PILL_RIGHT = -1
        const val KEY_LAPTOP_IP = "laptop_ip"
        const val KEY_LAPTOP_PORT = "laptop_port"
        const val KEY_PIN = "pin"
        const val KEY_LAPTOP_HOST = "laptop_host"
        const val KEY_LAPTOP_HOST_IP = "laptop_host_ip"
        const val KEY_HISTORY = "history"
        const val KEY_REDUCED_BLUR = "reduced_blur"
        const val KEY_LOCAL_NETWORK_ASKED = "local_network_asked"
        const val KEY_BAR_STYLE = "bar_style"
        const val BAR_STYLE_GLASS = "GLASS"
        const val BAR_STYLE_OBSIDIAN = "OBSIDIAN"
        const val BAR_STYLE_FLEX = "FLEX"

        const val DEFAULT_EDGE_PILL_Y = 400
        const val DEFAULT_PORT = 8765

        private val random = SecureRandom()

        fun generatePin(): String = String.format(java.util.Locale.US, "%04d", random.nextInt(10000))
    }
}
