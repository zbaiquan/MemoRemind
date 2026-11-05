package com.zbaiquan.memoremind.nativeapp.di

import android.app.Application
import com.zbaiquan.memoremind.nativeapp.core.config.AppConfig
import com.zbaiquan.memoremind.nativeapp.core.prefs.AppPrefs
import com.zbaiquan.memoremind.nativeapp.core.prefs.CredentialStore
import com.zbaiquan.memoremind.nativeapp.core.prefs.TokenStore
import com.zbaiquan.memoremind.nativeapp.data.model.UserInfo
import com.zbaiquan.memoremind.nativeapp.data.network.ApiClient
import com.zbaiquan.memoremind.nativeapp.data.network.RetrofitFactory
import com.zbaiquan.memoremind.nativeapp.data.repository.AuthRepository
import com.zbaiquan.memoremind.nativeapp.data.repository.ConfigRepository
import com.zbaiquan.memoremind.nativeapp.data.repository.ReminderRepository
import com.zbaiquan.memoremind.nativeapp.data.repository.TimelineRepository
import com.zbaiquan.memoremind.nativeapp.feature.asr.AsrModelManager
import com.zbaiquan.memoremind.nativeapp.feature.asr.NativeRuntimeManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/** 手写依赖容器（不用 Hilt，降低接入风险） */
class AppContainer(val app: Application) {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val appPrefs = AppPrefs(app)
    val tokenStore = TokenStore(app)

    /** 「记住账号密码」凭据（EncryptedSharedPreferences，明文不落盘） */
    val credentialStore = CredentialStore(app)

    /** 当前生效的后端地址（拦截器同步读取；DataStore 变更时刷新） */
    @Volatile
    private var currentBaseUrl: String = AppConfig.DEFAULT_BASE_URL

    /** 会话失效事件（401 时触发，UI 层据此回登录页） */
    val sessionExpiredEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val retrofitFactory = RetrofitFactory { tokenStore.readToken() }
    val apiClient = ApiClient(retrofitFactory, { currentBaseUrl }, ::onUnauthorized)

    val authRepository = AuthRepository(apiClient)
    val reminderRepository = ReminderRepository(apiClient)
    val timelineRepository = TimelineRepository(apiClient)
    val configRepository = ConfigRepository(apiClient)

    /** 端侧语音识别：模型文件与推理 runtime 均首次使用时下载（不内置 APK） */
    val asrModelManager = AsrModelManager(app)
    val nativeRuntimeManager = NativeRuntimeManager(app)

    private val _loggedIn = MutableStateFlow(tokenStore.readToken() != null)
    val loggedIn: StateFlow<Boolean> = _loggedIn

    private val _currentUser = MutableStateFlow(readCachedUser())
    val currentUser: StateFlow<UserInfo?> = _currentUser

    init {
        currentBaseUrl = runBlocking { appPrefs.baseUrlFlow.first() }
        appScope.launch {
            appPrefs.baseUrlFlow.collect { currentBaseUrl = it }
        }
    }

    fun currentBaseUrl(): String = currentBaseUrl

    /** 登录/注册成功：保存令牌并刷新当前用户 */
    suspend fun onLoginSuccess(token: String) {
        tokenStore.writeToken(token)
        _loggedIn.value = true
        try {
            val user = authRepository.me()
            _currentUser.value = user
            tokenStore.writeUserJson(userToJson(user))
        } catch (_: Exception) {
            // 拉取用户失败不阻塞登录
        }
    }

    /** 主动退出登录 */
    suspend fun logout() {
        authRepository.logout()
        clearSession()
    }

    fun clearSession() {
        tokenStore.clear()
        _currentUser.value = null
        _loggedIn.value = false
    }

    private fun onUnauthorized() {
        clearSession()
        sessionExpiredEvents.tryEmit(Unit)
    }

    private fun readCachedUser(): UserInfo? {
        return try {
            val raw = tokenStore.readUserJson() ?: return null
            val o = JSONObject(raw)
            UserInfo(
                id = o.optLong("id"),
                username = o.optString("username"),
                email = o.optString("email"),
                isAdmin = o.optBoolean("is_admin"),
                isVerified = o.optBoolean("is_verified"),
                isActive = o.optBoolean("is_active"),
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun userToJson(u: UserInfo): String = JSONObject()
        .put("id", u.id)
        .put("username", u.username)
        .put("email", u.email)
        .put("is_admin", u.isAdmin)
        .put("is_verified", u.isVerified)
        .put("is_active", u.isActive)
        .toString()
}
