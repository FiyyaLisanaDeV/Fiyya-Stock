package dev.fiyya.stockengine.data.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SecureConfigStore(context: Context) {
    private val prefs: SharedPreferences = runCatching {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "stock_engine_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }.getOrElse {
        context.getSharedPreferences("stock_engine_fallback_prefs", Context.MODE_PRIVATE)
    }

    var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL
        set(value) {
            val trimmed = value.trim().ifEmpty { DEFAULT_BASE_URL }
            val normalized = if (trimmed.endsWith("/")) trimmed else "$trimmed/"
            prefs.edit().putString(KEY_BASE_URL, normalized).apply()
        }

    var bearerToken: String
        get() = prefs.getString(KEY_TOKEN, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_TOKEN, value.trim()).apply()
        }

    var signedInUsername: String?
        get() = prefs.getString(KEY_USERNAME, null)
        set(value) {
            if (value.isNullOrBlank()) {
                prefs.edit().remove(KEY_USERNAME).apply()
            } else {
                prefs.edit().putString(KEY_USERNAME, value.trim()).apply()
            }
        }

    var darkTheme: Boolean
        get() = prefs.getBoolean(KEY_DARK_THEME, false)
        set(value) {
            prefs.edit().putBoolean(KEY_DARK_THEME, value).apply()
        }

    val isLoggedIn: Boolean
        get() = bearerToken.isNotBlank()

    fun clearSession() {
        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_USERNAME)
            .apply()
    }

    companion object {
        const val DEFAULT_BASE_URL = "http://43.173.32.238:8080/"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_TOKEN = "bearer_token"
        private const val KEY_USERNAME = "signed_in_username"
        private const val KEY_DARK_THEME = "dark_theme"
    }
}
