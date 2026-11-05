package com.zbaiquan.memoremind.nativeapp.core.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.zbaiquan.memoremind.nativeapp.core.config.AppConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "app_prefs")

/** 轻量本地偏好：非敏感配置（服务器地址、主题、更新策略、语音识别引擎） */
class AppPrefs(private val context: Context) {

    private object Keys {
        val BASE_URL = stringPreferencesKey("base_url")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val UPDATE_SKIP_VERSION = stringPreferencesKey("update_skip_version")
        val UPDATE_NO_REMIND = booleanPreferencesKey("update_no_remind")
        val UPDATE_LAST_CHECK = longPreferencesKey("update_last_check_ms")
        val UPDATE_FORCE_BYPASS_DATE = stringPreferencesKey("update_force_bypass_date")
        val SPEECH_ENGINE = stringPreferencesKey("speech_engine")
        val REMEMBER_CREDENTIALS = booleanPreferencesKey("remember_credentials")
    }

    // ---- 服务器地址 ----

    val baseUrlFlow: Flow<String> = context.dataStore.data.map {
        normalize(it[Keys.BASE_URL])
    }

    /** 用户是否从未设置过地址（用于提示先确认服务器） */
    val usingDefaultBaseUrlFlow: Flow<Boolean> = context.dataStore.data.map {
        it[Keys.BASE_URL] == null
    }

    suspend fun setBaseUrl(value: String) {
        context.dataStore.edit { it[Keys.BASE_URL] = normalize(value) }
    }

    // ---- 主题：light / dark / system ----

    val themeModeFlow: Flow<String> = context.dataStore.data.map {
        it[Keys.THEME_MODE] ?: "system"
    }

    suspend fun setThemeMode(mode: String) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode }
    }

    // ---- 应用内更新偏好 ----

    val updateSkipVersionFlow: Flow<String?> = context.dataStore.data.map { it[Keys.UPDATE_SKIP_VERSION] }
    suspend fun setUpdateSkipVersion(version: String?) {
        context.dataStore.edit { p ->
            if (version == null) p.remove(Keys.UPDATE_SKIP_VERSION) else p[Keys.UPDATE_SKIP_VERSION] = version
        }
    }

    val updateNoRemindFlow: Flow<Boolean> = context.dataStore.data.map { it[Keys.UPDATE_NO_REMIND] ?: false }
    suspend fun setUpdateNoRemind(value: Boolean) {
        context.dataStore.edit { it[Keys.UPDATE_NO_REMIND] = value }
    }

    val updateLastCheckMsFlow: Flow<Long> = context.dataStore.data.map { it[Keys.UPDATE_LAST_CHECK] ?: 0L }
    suspend fun setUpdateLastCheckMs(ms: Long) {
        context.dataStore.edit { it[Keys.UPDATE_LAST_CHECK] = ms }
    }

    /** 「临时跳过强制更新」的日期（yyyy-MM-dd）；等于今天则本次忽略强制更新（标题连点 7 次逃生口） */
    val updateForceBypassDateFlow: Flow<String?> = context.dataStore.data.map { it[Keys.UPDATE_FORCE_BYPASS_DATE] }
    suspend fun setUpdateForceBypassDate(date: String?) {
        context.dataStore.edit { p ->
            if (date == null) p.remove(Keys.UPDATE_FORCE_BYPASS_DATE) else p[Keys.UPDATE_FORCE_BYPASS_DATE] = date
        }
    }

    // ---- 语音识别引擎：native（端侧离线）/ system（系统识别） ----

    val speechEngineFlow: Flow<String> = context.dataStore.data.map {
        it[Keys.SPEECH_ENGINE] ?: "native"
    }

    suspend fun setSpeechEngine(engine: String) {
        context.dataStore.edit { it[Keys.SPEECH_ENGINE] = engine }
    }

    // ---- 「记住账号密码」勾选状态（仅开关，凭据本体在 CredentialStore 加密存储） ----

    val rememberCredentialsFlow: Flow<Boolean> = context.dataStore.data.map {
        it[Keys.REMEMBER_CREDENTIALS] ?: false
    }

    suspend fun setRememberCredentials(value: Boolean) {
        context.dataStore.edit { it[Keys.REMEMBER_CREDENTIALS] = value }
    }

    companion object {
        /** 规范化：去结尾斜杠；未写协议时默认补 http://（自建服务允许 IPv6 / 局域网地址） */
        fun normalize(url: String?): String {
            var v = url?.trim().orEmpty()
            if (v.isEmpty()) return AppConfig.DEFAULT_BASE_URL
            while (v.endsWith('/')) v = v.dropLast(1)
            if (!v.contains("://")) v = "http://$v"
            return v
        }
    }
}
