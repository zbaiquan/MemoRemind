package com.zbaiquan.memoremind.nativeapp.data.network

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.Field
import retrofit2.http.FieldMap
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.QueryMap

/**
 * 后端 REST 接口（FastAPI）。
 * 统一返回原始 Map（信封 {success, data|error} 由 ApiClient 解包；
 * 数字字段会被 Moshi 解析为 Double，模型层用 Number.toInt() 等转换）。
 */
interface ApiService {

    // ---- 认证 ----

    @FormUrlEncoded
    @POST("login")
    suspend fun login(
        @Field("username") username: String,
        @Field("password") password: String,
    ): Map<String, Any?>

    @FormUrlEncoded
    @POST("register")
    suspend fun register(
        @Field("username") username: String,
        @Field("email") email: String,
        @Field("password") password: String,
    ): Map<String, Any?>

    @GET("api/auth/me")
    suspend fun me(): Map<String, Any?>

    @GET("api/auth/config")
    suspend fun authConfig(): Map<String, Any?>

    @FormUrlEncoded
    @POST("logout")
    suspend fun logout(): Map<String, Any?>

    // ---- 提醒 ----

    @FormUrlEncoded
    @POST("api/reminders/parse")
    suspend fun parseReminders(@Field("text") text: String): Map<String, Any?>

    @POST("api/reminders/batch")
    // @JvmSuppressWildcards：Kotlin 会把可空泛型参数编译成 Java 通配符 Map<String, ?>，
    // Retrofit 的 @Body 校验禁止通配符，直接 IllegalArgumentException 闪退
    suspend fun createRemindersBatch(
        @Body body: Map<String, @JvmSuppressWildcards Any?>,
    ): Map<String, Any?>

    @FormUrlEncoded
    @POST("api/reminders")
    suspend fun createReminder(@FieldMap fields: Map<String, String>): Map<String, Any?>

    @GET("api/reminders")
    suspend fun listReminders(@QueryMap query: Map<String, String>): Map<String, Any?>

    @GET("api/reminders/{id}")
    suspend fun reminderDetail(@Path("id") id: Long): Map<String, Any?>

    @FormUrlEncoded
    @PUT("api/reminders/{id}")
    suspend fun updateReminder(
        @Path("id") id: Long,
        @FieldMap fields: Map<String, String>,
    ): Map<String, Any?>

    @DELETE("api/reminders/{id}")
    suspend fun deleteReminder(@Path("id") id: Long): Map<String, Any?>

    @FormUrlEncoded
    @POST("api/reminders/{id}/cancel")
    suspend fun cancelReminder(@Path("id") id: Long): Map<String, Any?>

    @GET("api/reminders/{id}/logs")
    suspend fun reminderLogs(@Path("id") id: Long): Map<String, Any?>

    // ---- 时间线 ----

    @FormUrlEncoded
    @POST("api/timeline/parse")
    suspend fun parseTimeline(@Field("text") text: String): Map<String, Any?>

    @POST("api/timeline/batch")
    suspend fun createTimelineBatch(
        @Body body: Map<String, @JvmSuppressWildcards Any?>,
    ): Map<String, Any?>

    @FormUrlEncoded
    @POST("api/timeline")
    suspend fun createTimelineRecord(@FieldMap fields: Map<String, String>): Map<String, Any?>

    @GET("api/timeline")
    suspend fun listTimeline(@QueryMap query: Map<String, String>): Map<String, Any?>

    @GET("api/timeline/{id}")
    suspend fun timelineDetail(@Path("id") id: Long): Map<String, Any?>

    @FormUrlEncoded
    @PUT("api/timeline/{id}")
    suspend fun updateTimelineRecord(
        @Path("id") id: Long,
        @FieldMap fields: Map<String, String>,
    ): Map<String, Any?>

    @DELETE("api/timeline/{id}")
    suspend fun deleteTimelineRecord(@Path("id") id: Long): Map<String, Any?>

    // ---- 个人配置 ----

    @GET("api/config/my")
    suspend fun myConfig(): Map<String, Any?>

    @FormUrlEncoded
    @POST("api/config")
    suspend fun saveConfig(@FieldMap fields: Map<String, String>): Map<String, Any?>

    @FormUrlEncoded
    @POST("api/config/webhook/test")
    suspend fun testWebhook(): Map<String, Any?>

    // ---- 应用更新策略（免登录）----

    @GET("api/app/version")
    suspend fun appVersion(): Map<String, Any?>
}
