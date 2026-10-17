package com.zbaiquan.memoremind.nativeapp.data.network

import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * API 调用包装：统一异常转换与信封解包。
 * - HTTP 非 2xx：解析 errorBody 的 error/detail/message
 * - 401：触发 onUnauthorized（清会话、回登录页）
 * - 连接/超时：归类为网络错误，给出可排查信息
 */
class ApiClient(
    private val factory: RetrofitFactory,
    private val baseUrlProvider: () -> String,
    private val onUnauthorized: () -> Unit,
) {
    val moshi get() = factory.moshi

    private val api: ApiService get() = factory.serviceFor(baseUrlProvider())

    /** 执行一次调用并统一转换异常 */
    suspend fun <T> call(block: suspend ApiService.() -> T): T {
        try {
            return api.block()
        } catch (e: HttpException) {
            throw toApiException(e)
        } catch (e: SocketTimeoutException) {
            throw ApiException("连接服务器超时，请检查服务器地址与网络", isNetworkError = true)
        } catch (e: IOException) {
            throw ApiException(
                "无法连接服务器，请检查网络与服务器地址\n底层错误：${e.message ?: e.javaClass.simpleName}",
                isNetworkError = true,
            )
        }
    }

    /** 校验信封 success 字段；失败抛 ApiException */
    fun ensureSuccess(body: Map<String, Any?>) {
        if (body["success"] == false) {
            throw ApiException((body["error"] ?: "操作失败").toString())
        }
    }

    /** 解析 {success, data} 中的 data 对象 */
    @Suppress("UNCHECKED_CAST")
    fun dataMap(body: Map<String, Any?>): Map<String, Any?> {
        return body["data"] as? Map<String, Any?> ?: emptyMap()
    }

    /** 解析 data 为列表 */
    @Suppress("UNCHECKED_CAST")
    fun dataList(body: Map<String, Any?>): List<Any?> {
        return body["data"] as? List<Any?> ?: emptyList()
    }

    private fun toApiException(e: HttpException): ApiException {
        val code = e.code()
        if (code == 401) onUnauthorized()
        var msg = "请求失败（HTTP $code）"
        try {
            val raw = e.response()?.errorBody()?.string()
            if (!raw.isNullOrBlank()) {
                val map = moshi.adapter(Map::class.java).fromJson(raw)
                val detail = map?.get("error") ?: map?.get("detail") ?: map?.get("message")
                if (detail != null && detail.toString().isNotBlank()) {
                    msg = detail.toString()
                }
            }
        } catch (_: Exception) {
            // 解析失败保留默认信息
        }
        return ApiException(msg, statusCode = code, isUnauthorized = code == 401)
    }
}
