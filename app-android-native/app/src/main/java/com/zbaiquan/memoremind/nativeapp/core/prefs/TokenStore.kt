package com.zbaiquan.memoremind.nativeapp.core.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * 敏感凭据存储：会话令牌与当前用户信息（EncryptedSharedPreferences，同步读写）。
 *
 * 部分机型（尤其 OEM 定制 Keystore）上加密密钥集可能损坏，导致读取/清空时抛
 * AEADBadTagException 等未受检异常并杀死进程（表现为点退出登录直接退到桌面）。
 * 三层防御：初始化失败删文件重建 → 重建失败降级普通存储 → 读写全部吞异常。
 */
class TokenStore(context: Context) {

    private val prefs: SharedPreferences = createPrefs(context)

    fun readToken(): String? = try {
        prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    fun writeToken(token: String) {
        runCatching { prefs.edit().putString(KEY_TOKEN, token).apply() }
    }

    fun readUserJson(): String? = try {
        prefs.getString(KEY_USER, null)
    } catch (_: Exception) {
        null
    }

    fun writeUserJson(json: String) {
        runCatching { prefs.edit().putString(KEY_USER, json).apply() }
    }

    fun clear() {
        runCatching { prefs.edit().clear().apply() }
    }

    private fun createPrefs(context: Context): SharedPreferences = try {
        createEncrypted(context)
    } catch (_: Exception) {
        // 密钥集损坏：删除旧文件后重建；仍失败则降级普通存储（牺牲加密保可用）
        runCatching { context.deleteSharedPreferences(PREFS_NAME) }
        try {
            createEncrypted(context)
        } catch (_: Exception) {
            context.getSharedPreferences("${PREFS_NAME}_fallback", Context.MODE_PRIVATE)
        }
    }

    private fun createEncrypted(context: Context): SharedPreferences =
        EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )

    private companion object {
        const val PREFS_NAME = "secure_prefs"
        const val KEY_TOKEN = "session_token"
        const val KEY_USER = "current_user"
    }
}
