package io.github.meet46.omnibar

import io.github.meet46.omnibar.ui.theme.DashText
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.KeyProtection
import android.util.Log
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.github.meet46.omnibar.ui.components.AccentPillButton
import io.github.meet46.omnibar.ui.components.IconTile
import io.github.meet46.omnibar.ui.components.OmniSwitch
import io.github.meet46.omnibar.ui.components.RowDivider
import io.github.meet46.omnibar.ui.components.confirm
import io.github.meet46.omnibar.ui.components.pressable
import io.github.meet46.omnibar.ui.components.reject
import io.github.meet46.omnibar.ui.components.tick
import io.github.meet46.omnibar.ui.components.toggle
import io.github.meet46.omnibar.ui.theme.OmniColors
import io.github.meet46.omnibar.ui.theme.OmniShapes
import io.github.meet46.omnibar.ui.theme.OmniSizes
import io.github.meet46.omnibar.ui.theme.OmniSpacing
import io.github.meet46.omnibar.ui.theme.OmniType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * pc unlock's request rules (pure, unit-tested; the laptop's login plugin checks the same):
 *   {"cmd":"unlock","ts":unix_ms,"nonce":"<16 random bytes, base64>","mac":"<base64>"}
 *   mac = HMAC-SHA256(unlock key, "unlock|" + ts + "|" + nonce)
 */
object PcUnlockRules {

    const val KEY_BYTES = 32
    const val NONCE_BYTES = 16
    const val MAC_ALGORITHM = "HmacSHA256"

    const val NOT_SET_UP = "Set up pc unlock in the dashboard first"
    const val TURNED_OFF = "pc unlock is off in the dashboard"
    const val UNLOCKED = "Laptop unlocked"
    const val BAD_KEY = "That isn't an unlock key: paste the line OmniUnlockSetup.exe showed"
    const val KEY_CHANGED = "Your phone's fingerprints changed: paste the unlock key again in the dashboard"
    const val NO_SCREEN_LOCK = "Set a screen lock (fingerprint or PIN) on this phone first"
    const val NO_PROMPT = "Couldn't open the fingerprint prompt"
    const val CONFIRM = "Confirm with your fingerprint"
    const val IS_LOCKED = "Laptop is locked"
    const val NOT_LOCKED = "Laptop isn't locked"
    const val WAKING = "Waiting for the laptop to wake up…"
    const val ASLEEP = "Laptop is asleep or offline: wake it (open the lid or press a key), then unlock"

    /**
     * The receiver's GET /lockstate answer: is the laptop locked? null if it isn't an answer.
     * Its "unlock_ready" isn't used: right after Win+L the login plugin needs a moment to start,
     * so the laptop itself waits for it when the unlock request arrives.
     */
    fun isLocked(body: String): Boolean? {
        val json = try {
            JSONObject(body)
        } catch (_: JSONException) {
            return null
        }
        if (json.opt("ok") != true) return null
        return json.opt("locked") as? Boolean
    }

    fun signedText(ts: Long, nonce: String): String = "unlock|$ts|$nonce"

    fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    /** The MAC with a plain key (tests; the app signs inside the Android Keystore). */
    fun sign(key: ByteArray, ts: Long, nonce: String): String {
        val mac = Mac.getInstance(MAC_ALGORITHM)
        mac.init(SecretKeySpec(key, MAC_ALGORITHM))
        return base64(mac.doFinal(signedText(ts, nonce).toByteArray(Charsets.US_ASCII)))
    }

    /** POST /cmd body. */
    fun body(ts: Long, nonce: String, mac: String): String =
        JSONObject().put("cmd", "unlock").put("ts", ts).put("nonce", nonce).put("mac", mac).toString()

    /** The 32-byte key from the base64 line OmniUnlockSetup.exe printed; null if it isn't one. */
    fun parseKey(text: String): ByteArray? {
        val cleaned = text.filterNot { it.isWhitespace() }
        if (cleaned.isEmpty()) return null
        val bytes = try {
            Base64.getDecoder().decode(cleaned)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return bytes.takeIf { it.size == KEY_BYTES } ?: run {
            bytes.fill(0)
            null
        }
    }

    /** What the phone shows for the laptop's answer (HTTP [code] + JSON [body]). */
    fun outcome(code: Int, body: String): PcUnlockOutcome {
        val json = try {
            JSONObject(body)
        } catch (_: JSONException) {
            null
        }
        val error = json?.optString("error").orEmpty()
        return when {
            code == 200 && json?.optBoolean("ok") == true -> PcUnlockOutcome(true, UNLOCKED)
            code == 200 -> PcUnlockOutcome(false, error.ifEmpty { "Unlock failed" })
            code == 401 -> PcUnlockOutcome(false, PcBridgeRules.WRONG_PIN)
            // Scripts before v4 don't know "unlock".
            code == 400 && error.equals("Unknown command", ignoreCase = true) -> PcUnlockOutcome(false, PcBridgeRules.OLD_SCRIPT)
            code == 404 -> PcUnlockOutcome(false, PcBridgeRules.OLD_SCRIPT)
            code == 400 && error.isNotEmpty() -> PcUnlockOutcome(false, "Unlock failed: $error")
            else -> PcUnlockOutcome(false, "PC error $code")
        }
    }
}

data class PcUnlockOutcome(val unlocked: Boolean, val message: String)

/**
 * pc unlock on the phone: the unlock key (imported into the Android Keystore, usable only after
 * a fingerprint or the phone's PIN, never logged or shown again), the setting, and the request.
 */
object PcUnlock {

    private const val TAG = "OmniUnlock"
    private const val KEY_ALIAS = "omnibar_pc_unlock"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val PREF_KEY_SAVED = "pc_unlock_key_saved"
    private const val PREF_ENABLED = "pc_unlock_enabled"
    /** Android 10 only: how long a fingerprint unlocks the key (no per-use crypto prompt there). */
    private const val LEGACY_AUTH_SECONDS = 15
    private const val CONNECT_SECONDS = 3L
    /**
     * Right after a wake the receiver waits up to 20 s for the lock screen's plugin, which then
     * waits up to 10 s for Windows to sign in.
     */
    private const val READ_SECONDS = 40L
    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val random = SecureRandom()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    fun hasKey(context: Context): Boolean = PreferencesManager(context).prefs.getBoolean(PREF_KEY_SAVED, false)

    /** On by default once a key is saved. */
    fun isEnabled(context: Context): Boolean = PreferencesManager(context).prefs.getBoolean(PREF_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        PreferencesManager(context).prefs.edit().putBoolean(PREF_ENABLED, enabled).apply()
    }

    /** Why "pc unlock" can't run now, or null. */
    fun problem(context: Context): String? {
        val prefs = PreferencesManager(context)
        return when {
            !hasKey(context) -> PcUnlockRules.NOT_SET_UP
            !isEnabled(context) -> PcUnlockRules.TURNED_OFF
            prefs.laptopIp.isBlank() -> PcBridgeRules.NOT_SET_UP
            !LocalNetworkAccess.granted(context) -> LocalNetworkAccess.NOT_GRANTED
            else -> null
        }
    }

    /** Imports the key into the Keystore; null on success, else what went wrong. */
    fun saveKey(context: Context, text: String): String? {
        val key = PcUnlockRules.parseKey(text) ?: return PcUnlockRules.BAD_KEY
        return try {
            val builder = KeyProtection.Builder(KeyProperties.PURPOSE_SIGN).setUserAuthenticationRequired(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
            } else {
                @Suppress("DEPRECATION")
                builder.setUserAuthenticationValidityDurationSeconds(LEGACY_AUTH_SECONDS)
            }
            keyStore().setEntry(KEY_ALIAS, KeyStore.SecretKeyEntry(SecretKeySpec(key, PcUnlockRules.MAC_ALGORITHM)), builder.build())
            PreferencesManager(context).prefs.edit().putBoolean(PREF_KEY_SAVED, true).putBoolean(PREF_ENABLED, true).apply()
            Log.i(TAG, "unlock key saved")
            null
        } catch (e: Exception) {
            Log.w(TAG, "couldn't save the unlock key: ${e.javaClass.simpleName}")
            if (e is IllegalStateException || e.cause is IllegalStateException) PcUnlockRules.NO_SCREEN_LOCK else "Couldn't save the key on this phone"
        } finally {
            key.fill(0)
        }
    }

    fun removeKey(context: Context) {
        try {
            keyStore().deleteEntry(KEY_ALIAS)
        } catch (_: Exception) {
            // Nothing to delete.
        }
        PreferencesManager(context).prefs.edit().putBoolean(PREF_KEY_SAVED, false).apply()
    }

    /** A Mac with the stored key, still to be unlocked by the prompt (Android 11+). */
    fun newMac(): Mac {
        val key = keyStore().getKey(KEY_ALIAS, null) as? SecretKey ?: throw IllegalStateException("no unlock key")
        return Mac.getInstance(PcUnlockRules.MAC_ALGORITHM).apply { init(key) }
    }

    /** Opens the fingerprint prompt (a transparent activity). False if it couldn't start. */
    fun launch(context: Context): Boolean = try {
        context.startActivity(
            Intent(context, BiometricActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        )
        true
    } catch (_: Exception) {
        false
    }

    /** Signs a fresh request with the unlocked [mac] and sends it; [done] runs on the main thread. */
    fun send(context: Context, mac: Mac, done: (PcUnlockOutcome) -> Unit) {
        val app = context.applicationContext
        val prefs = PreferencesManager(app)
        val ip = prefs.laptopIp.trim()
        val port = prefs.laptopPort
        val pin = prefs.pin.trim()
        val ts = System.currentTimeMillis()
        val nonceBytes = ByteArray(PcUnlockRules.NONCE_BYTES).also { random.nextBytes(it) }
        val nonce = PcUnlockRules.base64(nonceBytes)
        val signature = try {
            PcUnlockRules.base64(mac.doFinal(PcUnlockRules.signedText(ts, nonce).toByteArray(Charsets.US_ASCII)))
        } catch (e: Exception) {
            Log.w(TAG, "couldn't sign: ${e.javaClass.simpleName}")
            done(PcUnlockOutcome(false, "Couldn't sign the request on this phone"))
            return
        }
        LaptopSwitch.setBusy(app, LaptopSwitchRules.UNLOCKING)
        PcBridgeClient.appScope.launch {
            val outcome = try {
                val request = Request.Builder()
                    .url("http://${PcBridgeRules.urlHost(ip)}:$port/cmd")
                    .header("X-Omni-Pin", pin)
                    .post(PcUnlockRules.body(ts, nonce, signature).toRequestBody(JSON))
                    .build()
                client.newCall(request).execute().use { response ->
                    PcUnlockRules.outcome(response.code, response.body?.string().orEmpty())
                }
            } catch (_: IOException) {
                PcUnlockOutcome(false, PcBridgeRules.unreachable(ip, port))
            } catch (_: IllegalArgumentException) {
                PcUnlockOutcome(false, PcBridgeRules.unreachable(ip, port))
            } catch (_: SecurityException) {
                PcUnlockOutcome(false, PcBridgeRules.unreachable(ip, port))
            }
            Log.i(TAG, if (outcome.unlocked) "laptop unlocked" else "unlock failed")
            if (outcome.unlocked) LaptopSwitch.remember(app, LaptopLock.UNLOCKED) else LaptopSwitch.setBusy(app, null)
            withContext(Dispatchers.Main) { done(outcome) }
        }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
}

/**
 * Transparent: shows the fingerprint prompt (fingerprint, or the phone's PIN), signs one request
 * with the unlocked key, finishes at once and reports with a Toast (the bar isn't on screen).
 */
class BiometricActivity : Activity() {

    private companion object {
        const val TAG = "OmniUnlock"
    }

    private var cancel: CancellationSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext
        // Laptop widget: lock or unlock, whichever the laptop needs (locking needs no
        // pc unlock key, so its checks wait until an unlock is needed).
        val toggle = intent?.getBooleanExtra(LaptopSwitch.EXTRA_TOGGLE, false) == true
        if (!toggle) {
            PcUnlock.problem(app)?.let {
                finishWith(it)
                return
            }
        } else {
            LaptopSwitch.setBusy(app, LaptopSwitchRules.CHECKING)
        }
        // First make sure the laptop is there and locked. Just after a wake its Wi-Fi is still
        // reconnecting, so this waits (up to 25 s) before the prompt: the request is signed only
        // once the laptop can take it, so it's never stale.
        val prefs = PreferencesManager(app)
        val ip = prefs.laptopIp.trim()
        PcBridgeClient.appScope.launch {
            var answer = PcBridgeClient.isLocked(app, ip, prefs.laptopPort, prefs.pin)
            if (answer.exceptionOrNull().isUnreachable) {
                withContext(Dispatchers.Main) { toast(app, PcUnlockRules.WAKING) }
                if (toggle) LaptopSwitch.setBusy(app, LaptopSwitchRules.WAKING)
                answer = PcBridgeClient.waitForLaptop(app, ip, prefs.laptopPort, prefs.pin)
            }
            LaptopSwitch.remember(app, LaptopSwitchRules.fromAnswer(answer))
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                answer.fold(
                    onSuccess = { locked ->
                        val problem = if (toggle && locked) PcUnlock.problem(app) else null
                        when {
                            problem != null -> finishWith(problem)
                            locked -> showPrompt()
                            toggle -> {
                                // Unlocked: lock it (the widget shows "Locking…", then "Locked").
                                LaptopSwitch.lock(app)
                                finishQuietly()
                            }
                            else -> finishWith(PcUnlockRules.NOT_LOCKED)
                        }
                    },
                    onFailure = { e ->
                        when {
                            e.isUnreachable -> finishWith(PcUnlockRules.ASLEEP)
                            // A receiver without /lockstate: let the laptop answer for itself.
                            (e as? BeamException)?.failure == BeamFailure.OldScript ->
                                PcUnlock.problem(app)?.let { finishWith(it) } ?: showPrompt()
                            else -> finishWith(e.beamMessage)
                        }
                    },
                )
            }
        }
    }

    private val Throwable?.isUnreachable: Boolean
        get() = (this as? BeamException)?.failure == BeamFailure.Unreachable

    private fun showPrompt() {
        val app = applicationContext
        // Android 11+: the key is unlocked for this one signature by the prompt itself (crypto
        // object). Android 10: the prompt unlocks it for a few seconds, so it's opened afterwards.
        val perUse = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val mac = if (perUse) (openMac() ?: return) else null

        val prefs = PreferencesManager(app)
        val builder = BiometricPrompt.Builder(this)
            .setTitle("Unlock laptop")
            .setSubtitle(prefs.laptopName(prefs.laptopIp))
            .setConfirmationRequired(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val manager = getSystemService(BiometricManager::class.java)
            val allowed = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            val status = manager?.canAuthenticate(allowed) ?: BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE
            if (status == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
                finishWith(PcUnlockRules.NO_SCREEN_LOCK)
                return
            }
            if (status != BiometricManager.BIOMETRIC_SUCCESS) {
                Log.w(TAG, "fingerprint prompt unavailable ($status)")
                finishWith(PcUnlockRules.NO_PROMPT)
                return
            }
        }
        val prompt = builder.build()
        val signal = CancellationSignal().also { cancel = it }
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val unlocked = result.cryptoObject?.mac ?: mac ?: openMac() ?: return
                // The request goes on in the app's scope; nothing of ours stays on screen.
                PcUnlock.send(app, unlocked) { outcome -> toast(app, outcome.message) }
                finishQuietly()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val cancelled = errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                if (cancelled) finishQuietly() else finishWith(errString.toString())
            }
        }
        try {
            if (mac != null) {
                prompt.authenticate(BiometricPrompt.CryptoObject(mac), signal, mainExecutor, callback)
            } else {
                prompt.authenticate(signal, mainExecutor, callback)
            }
        } catch (e: Exception) {
            Log.w(TAG, "couldn't show the fingerprint prompt: ${e.javaClass.simpleName}")
            finishWith(PcUnlockRules.NO_PROMPT)
        }
    }

    /** The key, ready to sign; null (and the activity finishing with why) if it can't be used. */
    private fun openMac(): Mac? = try {
        PcUnlock.newMac()
    } catch (_: KeyPermanentlyInvalidatedException) {
        // New fingerprints were added: Android threw the key away. It has to be pasted again.
        PcUnlock.removeKey(applicationContext)
        finishWith(PcUnlockRules.KEY_CHANGED)
        null
    } catch (_: IllegalStateException) {
        // The key isn't in the Keystore any more.
        PcUnlock.removeKey(applicationContext)
        finishWith(PcUnlockRules.NOT_SET_UP)
        null
    } catch (_: Exception) {
        finishWith("Couldn't use the unlock key on this phone")
        null
    }

    override fun onDestroy() {
        cancel?.cancel()
        cancel = null
        super.onDestroy()
    }

    private fun finishQuietly() {
        cancel = null
        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    private fun finishWith(message: String) {
        toast(applicationContext, message)
        finishQuietly()
    }

    private fun toast(context: Context, message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
}

/** Dashboard "PC Unlock": the unlock key (pasted once), the switch, and how to set it up. */
@Composable
fun PcUnlockSettingRows() {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var saved by remember { mutableStateOf(PcUnlock.hasKey(context)) }
    var enabled by remember { mutableStateOf(PcUnlock.isEnabled(context)) }
    var keyText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    if (saved) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = enabled, interactionSource = null, indication = null, role = Role.Switch) { on ->
                    haptics.toggle(on)
                    PcUnlock.setEnabled(context, on)
                    enabled = on
                }
                .heightIn(min = OmniSizes.touchTarget)
                .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(icon = Icons.Rounded.LockOpen, color = OmniColors.accent)
            Spacer(Modifier.width(OmniSpacing.s8))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4)) {
                Text(text = "PC Unlock", style = DashText.rowTitle)
                Text(
                    text = if (enabled) {
                        "Lock the laptop, type “pc unlock” in the bar, then confirm with your fingerprint."
                    } else {
                        "Off: “pc unlock” does nothing."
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
                .pressable(onClickLabel = "Remove the unlock key") {
                    haptics.tick()
                    PcUnlock.removeKey(context)
                    saved = false
                }
                .heightIn(min = OmniSizes.touchTarget)
                .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4)) {
                Text(text = "Remove unlock key", style = DashText.rowTitle, color = DashText.warning)
                Text(text = "Then paste a new one (OmniUnlockSetup.exe --new-key on the laptop).", style = DashText.rowCaption)
            }
        }
    } else {
        Column(
            modifier = Modifier.padding(OmniSpacing.s16),
            verticalArrangement = Arrangement.spacedBy(OmniSpacing.s12),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(icon = Icons.Rounded.LockOpen, color = OmniColors.accent)
                Spacer(Modifier.width(OmniSpacing.s8))
                Text(text = "PC Unlock", style = DashText.rowTitle)
            }
            Text(
                text = "How to set up: on the laptop, run tools\\OmniUnlockSetup.exe in an admin terminal; it shows the " +
                    "unlock key once. Paste it here. Then lock the laptop and type “pc unlock” in the bar.",
                style = DashText.rowCaption,
            )
            UnlockKeyField(
                value = keyText,
                onValueChange = {
                    keyText = it
                    error = null
                },
                error = error,
            )
            AccentPillButton(
                text = "Save unlock key",
                onClick = {
                    val problem = PcUnlock.saveKey(context, keyText)
                    keyText = ""
                    if (problem == null) {
                        haptics.confirm()
                        saved = true
                        enabled = true
                    } else {
                        haptics.reject()
                        error = problem
                    }
                },
            )
        }
    }
}

/** Like the dashboard's other fields, but the key is hidden (and never shown again once saved). */
@Composable
private fun UnlockKeyField(value: String, onValueChange: (String) -> Unit, error: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4)) {
        Text(text = "Unlock key", style = DashText.rowCaption, modifier = Modifier.padding(start = OmniSpacing.s4))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            isError = error != null,
            textStyle = DashText.input,
            shape = OmniShapes.field,
            placeholder = { Text(text = "Paste the key", style = DashText.input, color = DashText.secondary) },
            supportingText = error?.let { { Text(text = it, style = DashText.rowCaption, color = DashText.warning) } },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = DashText.primary,
                unfocusedTextColor = DashText.primary,
                errorTextColor = DashText.primary,
                focusedContainerColor = OmniColors.surfaceHigh,
                unfocusedContainerColor = OmniColors.surfaceHigh,
                errorContainerColor = OmniColors.surfaceHigh,
                cursorColor = OmniColors.accent,
                errorCursorColor = OmniColors.accent,
                focusedBorderColor = OmniColors.accent,
                unfocusedBorderColor = OmniColors.clear,
                errorBorderColor = DashText.warning,
            ),
        )
    }
}

/** Dashboard "PC Unlock": put the Laptop widget (lock / unlock with one tap) on the home screen. */
@Composable
fun LaptopWidgetRow() {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var note by remember { mutableStateOf<String?>(null) }
    RowDivider()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(onClickLabel = "Add the Laptop widget to the home screen") {
                if (LaptopWidget.requestPin(context)) {
                    haptics.confirm()
                    note = null
                } else {
                    haptics.reject()
                    note = "Your home screen can't add it from here: long-press it → Widgets → Omni-Bar."
                }
            }
            .heightIn(min = OmniSizes.touchTarget)
            .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon = Icons.Rounded.Widgets, color = OmniColors.accent)
        Spacer(Modifier.width(OmniSpacing.s8))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4)) {
            Text(text = "Add Laptop widget", style = DashText.rowTitle)
            Text(
                text = note ?: "Lock or unlock the laptop with one tap from your home screen. Unlocking still asks for your fingerprint.",
                style = DashText.rowCaption,
                color = if (note != null) DashText.warning else androidx.compose.ui.graphics.Color.Unspecified,
            )
        }
    }
    // The widget's look: changes the widgets already on the home screen at once.
    var style by remember { mutableStateOf(LaptopWidget.style(context)) }
    Column(
        modifier = Modifier.padding(start = OmniSpacing.s16, end = OmniSpacing.s16, bottom = OmniSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(OmniSpacing.s8),
    ) {
        Text(text = "Widget style", style = DashText.rowCaption, modifier = Modifier.padding(start = OmniSpacing.s4))
        io.github.meet46.omnibar.ui.components.SegmentedControl(
            options = LaptopWidgetStyle.entries.map { it.label },
            selectedIndex = style.ordinal,
            onSelect = { index ->
                haptics.tick()
                style = LaptopWidgetStyle.entries[index]
                LaptopWidget.setStyle(context, style)
            },
        )
    }
}
