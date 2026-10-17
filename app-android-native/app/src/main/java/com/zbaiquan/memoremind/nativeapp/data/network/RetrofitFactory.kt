package com.zbaiquan.memoremind.nativeapp.data.network

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.zbaiquan.memoremind.nativeapp.core.config.AppConfig
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Retrofit 工厂：按 baseUrl 缓存重建（用户在设置页改服务器地址后生效）。
 * 统一注入 Accept: application/json（否则后端错误时返回 303 页面重定向）
 * 与 Cookie: session_token=xxx 会话头。
 */
class RetrofitFactory(
    private val tokenProvider: () -> String?,
) {
    val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    @Volatile
    private var cachedUrl: String? = null

    @Volatile
    private var cachedService: ApiService? = null

    @Synchronized
    fun serviceFor(baseUrl: String): ApiService {
        cachedService?.takeIf { cachedUrl == baseUrl }?.let { return it }

        val client = OkHttpClient.Builder()
            .connectTimeout(AppConfig.CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(AppConfig.RECEIVE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(AppConfig.CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .addInterceptor { chain ->
                val builder = chain.request().newBuilder()
                    .header("Accept", "application/json")
                tokenProvider()?.takeIf { it.isNotEmpty() }?.let { token ->
                    builder.header("Cookie", "session_token=$token")
                }
                chain.proceed(builder.build())
            }
            .build()

        val service = Retrofit.Builder()
            .baseUrl("$baseUrl/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(ApiService::class.java)

        cachedUrl = baseUrl
        cachedService = service
        return service
    }
}
