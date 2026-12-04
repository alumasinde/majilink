package ke.co.majilink.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import ke.co.majilink.data.api.ApiClient
import ke.co.majilink.data.api.AuthPayload
import ke.co.majilink.data.api.UserDto
import java.util.UUID

/**
 * Tokens live in EncryptedSharedPreferences (AES-256, key held in the Android
 * Keystore). Biometric data never leaves the device: the fingerprint only guards
 * the session token via BiometricPrompt.
 */
object SessionStore {

    private const val PREFS = "majilink_session"
    private const val KEY_ACCESS = "access_token"
    private const val KEY_REFRESH = "refresh_token"
    private const val KEY_DEVICE = "device_uid"
    private const val KEY_IDENTIFIER = "identifier"
    private const val KEY_USER = "user_json"
    private const val KEY_MODE = "mode"
    private const val KEY_BIOMETRIC = "biometric_gate"
    private const val KEY_PIN_SET = "pin_set"

    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        prefs = EncryptedSharedPreferences.create(
            context.applicationContext,
            PREFS,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    var accessToken: String?
        get() = prefs.getString(KEY_ACCESS, null)
        set(value) = prefs.edit().putString(KEY_ACCESS, value).apply()

    var refreshToken: String?
        get() = prefs.getString(KEY_REFRESH, null)
        set(value) = prefs.edit().putString(KEY_REFRESH, value).apply()

    var identifier: String?
        get() = prefs.getString(KEY_IDENTIFIER, null)
        set(value) = prefs.edit().putString(KEY_IDENTIFIER, value).apply()

    var mode: String
        get() = prefs.getString(KEY_MODE, "customer") ?: "customer"
        set(value) = prefs.edit().putString(KEY_MODE, value).apply()

    var biometricGate: Boolean
        get() = prefs.getBoolean(KEY_BIOMETRIC, false)
        set(value) = prefs.edit().putBoolean(KEY_BIOMETRIC, value).apply()

    val deviceUid: String
        get() {
            val existing = prefs.getString(KEY_DEVICE, null)
            if (existing != null) return existing
            val generated = UUID.randomUUID().toString()
            prefs.edit().putString(KEY_DEVICE, generated).apply()
            return generated
        }

    val deviceName: String
        get() = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim()

    /** True once this device has a quick-sign-in PIN on the server. */
    var pinSet: Boolean
        get() = prefs.getBoolean(KEY_PIN_SET, false)
        set(value) = prefs.edit().putBoolean(KEY_PIN_SET, value).apply()

    fun save(payload: AuthPayload) {
        prefs.edit()
            .putString(KEY_ACCESS, payload.accessToken)
            .putString(KEY_REFRESH, payload.refreshToken)
            .putString(KEY_USER, ApiClient.gson.toJson(payload.user))
            .putBoolean(KEY_PIN_SET, payload.device.pinSet)
            .apply()
    }

    fun saveUser(user: UserDto) {
        prefs.edit().putString(KEY_USER, ApiClient.gson.toJson(user)).apply()
        if (mode == "vendor" && user.modes.contains("vendor").not()) mode = "customer"
    }

    fun user(): UserDto? {
        val raw = prefs.getString(KEY_USER, null) ?: return null
        return try {
            ApiClient.gson.fromJson(raw, UserDto::class.java)
        } catch (e: Exception) {
            null
        }
    }

    val isLoggedIn: Boolean
        get() = !accessToken.isNullOrBlank()

    val hasVendorMode: Boolean
        get() = user()?.modes?.contains("vendor") == true

    /**
     * Bumped whenever the signed-in user changes: sign-in, sign-out, or the server
     * refusing to renew the session. The whole screen tree and its view models are
     * keyed on this, so one user's orders and pins never show for the next user,
     * and an expired session lands on the sign-in screen instead of 401 banners.
     */
    var signedOutEpoch by mutableIntStateOf(0)
        private set

    /**
     * Set while the app is locked behind the fingerprint gate. Cleared by a
     * successful unlock for the rest of the process.
     */
    var unlocked: Boolean = false

    /** Starts a fresh screen tree for the user that just signed in. */
    fun beginSession() {
        unlocked = true
        signedOutEpoch++
    }

    /** Drops the session but keeps the device identity, mode and biometric preference. */
    fun forceExpire() {
        prefs.edit().remove(KEY_ACCESS).remove(KEY_REFRESH).remove(KEY_USER).apply()
        signedOutEpoch++
    }

    /**
     * Explicit sign-out. The device id stays so the server keeps recognising this
     * phone; the account details, PIN flag and biometric gate go with the user.
     */
    fun clear() {
        val device = deviceUid
        prefs.edit().clear().putString(KEY_DEVICE, device).apply()
        unlocked = false
        signedOutEpoch++
    }
}
