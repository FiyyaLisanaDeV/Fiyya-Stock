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
            val normalized = value.trim().let { if (it.endsWith("/")) it else "$it/" }
            prefs.edit().putString(KEY_BASE_URL, normalized).apply()
        }

    var bearerToken: String
        get() = prefs.getString(KEY_TOKEN, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_TOKEN, value.trim()).apply()
        }

    var darkTheme: Boolean
        get() = prefs.getBoolean(KEY_DARK_THEME, false)
        set(value) {
            prefs.edit().putBoolean(KEY_DARK_THEME, value).apply()
        }

    var googleWebClientId: String
        get() = prefs.getString(KEY_GOOGLE_CLIENT_ID, DEFAULT_GOOGLE_WEB_CLIENT_ID) ?: DEFAULT_GOOGLE_WEB_CLIENT_ID
        set(value) {
            prefs.edit().putString(KEY_GOOGLE_CLIENT_ID, value.trim()).apply()
        }

    var signedInEmail: String?
        get() = prefs.getString(KEY_SIGNED_IN_EMAIL, null)
        set(value) {
            if (value.isNullOrBlank()) {
                prefs.edit().remove(KEY_SIGNED_IN_EMAIL).apply()
            } else {
                prefs.edit().putString(KEY_SIGNED_IN_EMAIL, value.trim()).apply()
            }
        }

    fun clearSession() {
        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_SIGNED_IN_EMAIL)
            .apply()
    }

    companion object {
        const val DEFAULT_BASE_URL = "http://43.173.32.238:8080/"
        const val DEFAULT_GOOGLE_WEB_CLIENT_ID =
            "1020410219661-g67drtiscd8oce53i6rqrjc3fr2avde3.apps.googleusercontent.com"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_TOKEN = "bearer_token"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_GOOGLE_CLIENT_ID = "google_web_client_id"
        private const val KEY_SIGNED_IN_EMAIL = "signed_in_email"
    }
}
