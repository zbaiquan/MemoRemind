package com.zbaiquan.memoremind.nativeapp.data.repository

import com.zbaiquan.memoremind.nativeapp.data.model.AuthConfig
import com.zbaiquan.memoremind.nativeapp.data.model.RegisterResult
import com.zbaiquan.memoremind.nativeapp.data.model.UserInfo
import com.zbaiquan.memoremind.nativeapp.data.network.ApiClient
import com.zbaiquan.memoremind.nativeapp.data.network.ApiException
import kotlinx.coroutines.CancellationException

class AuthRepository(private val api: ApiClient) {

    /** 获取注册/验证相关配置（无需登录） */
    suspend fun fetchAuthConfig(): AuthConfig =
        AuthConfig.fromJson(api.dataMap(api.call { authConfig() }))

    /** 登录：后端在 JSON 模式下直接返回会话令牌（body 顶层 token 字段） */
    suspend fun login(username: String, password: String): String {
        val body = api.call { login(username, password) }
        api.ensureSuccess(body)
        val token = (body["token"] ?: "").toString()
        if (token.isEmpty()) throw ApiException("登录失败：服务器未返回会话令牌")
        return token
    }

    /** 注册：可能直接返回令牌，也可能需要邮箱验证 */
    suspend fun register(username: String, email: String, password: String): RegisterResult {
        val body = api.call { register(username, email, password) }
        api.ensureSuccess(body)
        return RegisterResult(
            needVerify = body["need_verify"] == true,
            token = body["token"]?.toString(),
            message = body["message"]?.toString(),
        )
    }

    suspend fun me(): UserInfo = UserInfo.fromJson(api.dataMap(api.call { me() }))

    /** 登出失败不应阻塞本地清理：捕获所有异常，避免未受检异常穿透导致进程崩溃 */
    suspend fun logout() {
        try {
            api.call { logout() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }
}
