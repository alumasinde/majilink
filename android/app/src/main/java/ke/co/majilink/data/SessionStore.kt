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

    /*
     * EncryptedSharedPreferences decrypts on every read, and these values are read
     * on every request and many recompositions. Keep a write-through copy in memory.
     */
    private val memo = HashMap<String, Any?>()
    private var userMemo: UserDto? = null
    private var userLoaded = false

    private fun str(key: String, default: String? = null): String? = synchronized(memo) {
        if (memo.containsKey(key)) memo[key] as String? else prefs.getString(key, default).also { memo[key] = it }
    }

    private fun putStr(key: String, value: String?) {
        synchronized(memo) { memo[key] = value }
        prefs.edit().putString(key, value).apply()
    }

    private fun bool(key: String): Boolean = synchronized(memo) {
        (memo[key] as Boolean?) ?: prefs.getBoolean(key, false).also { memo[key] = it }
    }

    private fun putBool(key: String, value: Boolean) {
        synchronized(memo) { memo[key] = value }
        prefs.edit().putBoolean(key, value).apply()
    }

    private fun forget(vararg keys: String) = synchronized(memo) {
        keys.forEach { memo.remove(it) }
        userMemo = null
        userLoaded = false
    }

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
        get() = str(KEY_ACCESS)
        set(value) = putStr(KEY_ACCESS, value)

    var refreshToken: String?
        get() = str(KEY_REFRESH)
        set(value) = putStr(KEY_REFRESH, value)

    var identifier: String?
        get() = str(KEY_IDENTIFIER)
        set(value) = putStr(KEY_IDENTIFIER, value)

    var mode: String
        get() = str(KEY_MODE) ?: "customer"
        set(value) = putStr(KEY_MODE, value)

    var biometricGate: Boolean
        get() = bool(KEY_BIOMETRIC)
        set(value) = putBool(KEY_BIOMETRIC, value)

    val deviceUid: String
        get() {
            val existing = str(KEY_DEVICE)
            if (existing != null) return existing
            val generated = UUID.randomUUID().toString()
            putStr(KEY_DEVICE, generated)
            return generated
        }

    val deviceName: String
        get() = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim()

    /** True once this device has a quick-sign-in PIN on the server. */
    var pinSet: Boolean
        get() = bool(KEY_PIN_SET)
        set(value) = putBool(KEY_PIN_SET, value)

    fun save(payload: AuthPayload) {
        forget(KEY_ACCESS, KEY_REFRESH, KEY_USER, KEY_PIN_SET)
        prefs.edit()
            .putString(KEY_ACCESS, payload.accessToken)
            .putString(KEY_REFRESH, payload.refreshToken)
            .putString(KEY_USER, ApiClient.gson.toJson(payload.user))
            .putBoolean(KEY_PIN_SET, payload.device.pinSet)
            .apply()
    }

    fun saveUser(user: UserDto) {
        forget(KEY_USER)
        prefs.edit().putString(KEY_USER, ApiClient.gson.toJson(user)).apply()
        if (mode == "vendor" && user.modes.contains("vendor").not()) mode = "customer"
    }

    fun user(): UserDto? = synchronized(memo) {
        if (userLoaded) return userMemo
        val raw = prefs.getString(KEY_USER, null)
        userMemo = raw?.let {
            try {
                ApiClient.gson.fromJson(it, UserDto::class.java)
            } catch (e: Exception) {
                null
            }
        }
        userLoaded = true
        userMemo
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
        forget(KEY_ACCESS, KEY_REFRESH, KEY_USER)
        prefs.edit().remove(KEY_ACCESS).remove(KEY_REFRESH).remove(KEY_USER).apply()
        signedOutEpoch++
    }

    /**
     * Explicit sign-out. The device id stays so the server keeps recognising this
     * phone; the account details, PIN flag and biometric gate go with the user.
     */
    fun clear() {
        val device = deviceUid
        synchronized(memo) { memo.clear() }
        forget()
        prefs.edit().clear().putString(KEY_DEVICE, device).apply()
        unlocked = false
        signedOutEpoch++
    }
}
