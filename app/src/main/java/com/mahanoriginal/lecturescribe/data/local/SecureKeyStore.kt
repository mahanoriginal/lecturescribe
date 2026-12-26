package com.mahanoriginal.lecturescribe.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SecureKeyStore(context: Context) {

    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context.applicationContext,
            PREFS_FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun getApiKey(): String? {
        val value = prefs.getString(KEY_GEMINI_API, null)?.trim()
        return if (value.isNullOrEmpty()) null else value
    }

    fun setApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(KEY_GEMINI_API).apply()
        } else {
            prefs.edit().putString(KEY_GEMINI_API, trimmed).apply()
        }
    }

    fun clearApiKey() {
        prefs.edit().remove(KEY_GEMINI_API).apply()
    }

    fun hasApiKey(): Boolean = getApiKey() != null

    companion object {
        private const val PREFS_FILE_NAME = "lecturescribe_secure_prefs"
        private const val KEY_GEMINI_API = "gemini_api_key"
    }
}
