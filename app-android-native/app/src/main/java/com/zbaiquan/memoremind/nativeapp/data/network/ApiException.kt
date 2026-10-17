package com.zbaiquan.memoremind.nativeapp.data.network

/** 统一的业务异常，屏蔽底层网络库细节，便于上层统一展示 */
class ApiException(
    override val message: String,
    val statusCode: Int? = null,
    val isNetworkError: Boolean = false,
    val isUnauthorized: Boolean = false,
) : Exception(message) {
    override fun toString(): String = message
}
