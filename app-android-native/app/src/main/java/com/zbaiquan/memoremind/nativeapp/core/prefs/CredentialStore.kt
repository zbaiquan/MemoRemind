package com.zbaiquan.memoremind.nativeapp.core.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * 「记住账号密码」凭据存储：仅使用 EncryptedSharedPreferences
 * （键名 AES256-SIV、值 AES256-GCM），口令不以明文落盘。
 *
 * 与 TokenStore 不同，这里不做明文降级：加密容器不可用时不持久化，
 * 只是本次登录无法记住，避免口令落在普通 SharedPreferences 中。
 */
class CredentialStore(context: Context) {

    private val prefs: SharedPreferences? = createOrNull(context)

    /** 返回 (用户名, 密码)；无保存或解密失败时返回 null */
    fun load(): Pair<String, String>? {
        val p = prefs ?: return null
        return try {
            val username = p.getString(KEY_USERNAME, null)?.takeIf { it.isNotEmpty() } ?: return null
            val password = p.getString(KEY_PASSWORD, null)?.takeIf { it.isNotEmpty() } ?: return null
            username to password
        } catch (_: Exception) {
            null
        }
    }

    fun save(username: String, password: String) {
        val p = prefs ?: return
        runCatching {
            p.edit()
                .putString(KEY_USERNAME, username)
                .putString(KEY_PASSWORD, password)
                .apply()
        }
    }

    fun clear() {
        val p = prefs ?: return
        runCatching { p.edit().remove(KEY_USERNAME).remove(KEY_PASSWORD).apply() }
    }

    private companion object {
        const val PREFS_NAME = "secure_credentials"
        const val KEY_USERNAME = "remembered_username"
        const val KEY_PASSWORD = "remembered_password"

        /** 首次创建失败（密钥集损坏）时删除旧容器重建一次；仍失败则禁用该功能 */
        fun createOrNull(context: Context): SharedPreferences? = try {
            createEncrypted(context)
        } catch (_: Exception) {
            runCatching { context.deleteSharedPreferences(PREFS_NAME) }
            runCatching { createEncrypted(context) }.getOrNull()
        }

        fun createEncrypted(context: Context): SharedPreferences =
            EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
    }
}
