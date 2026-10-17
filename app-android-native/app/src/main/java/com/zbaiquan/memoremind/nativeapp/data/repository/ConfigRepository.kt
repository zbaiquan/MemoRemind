package com.zbaiquan.memoremind.nativeapp.data.repository

import com.zbaiquan.memoremind.nativeapp.data.model.AppVersionInfo
import com.zbaiquan.memoremind.nativeapp.data.model.UserServerConfig
import com.zbaiquan.memoremind.nativeapp.data.network.ApiClient

class ConfigRepository(private val api: ApiClient) {

    suspend fun getMyConfig(): UserServerConfig =
        UserServerConfig.fromJson(api.dataMap(api.call { myConfig() }))

    /** 保存个人配置；空字符串表示不修改已有密钥（与后端约定一致） */
    suspend fun saveMyConfig(
        webhookUrl: String,
        webhookType: String,
        webhookSecret: String,
        webhookKeywords: String,
        llmApiUrl: String,
        llmApiKey: String,
        llmModel: String,
    ) {
        api.call {
            saveConfig(
                mapOf(
                    "_scope" to "user",
                    "webhook_url" to webhookUrl,
                    "webhook_type" to webhookType,
                    "webhook_secret" to webhookSecret,
                    "webhook_keywords" to webhookKeywords,
                    "llm_api_url" to llmApiUrl,
                    "llm_api_key" to llmApiKey,
                    "llm_model" to llmModel,
                ),
            )
        }
    }

    /** 触发一次测试推送，返回结果文案 */
    suspend fun testWebhook(): String {
        val body = api.call { testWebhook() }
        return if (body["success"] == true) {
            (body["message"] ?: "推送成功").toString()
        } else {
            (body["error"] ?: "推送失败").toString()
        }
    }

    /** 应用更新策略（免登录） */
    suspend fun fetchAppVersion(): AppVersionInfo =
        AppVersionInfo.fromJson(api.dataMap(api.call { appVersion() }))
}
