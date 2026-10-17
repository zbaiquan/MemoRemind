package com.zbaiquan.memoremind.nativeapp.core.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** 敏感凭据存储：会话令牌与当前用户信息（EncryptedSharedPreferences，同步读写） */
class TokenStore(context: Context) {

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "secure_prefs",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    fun readToken(): String? = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotEmpty() }

    fun writeToken(token: String) {
        prefs.edit().putString(KEY_TOKEN, token).apply()
    }

    fun readUserJson(): String? = prefs.getString(KEY_USER, null)

    fun writeUserJson(json: String) {
        prefs.edit().putString(KEY_USER, json).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_TOKEN = "session_token"
        const val KEY_USER = "current_user"
    }
}
