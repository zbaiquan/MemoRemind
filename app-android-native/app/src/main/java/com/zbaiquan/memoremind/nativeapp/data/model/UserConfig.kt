package com.zbaiquan.memoremind.nativeapp.data.model

/** 个人推送与模型配置（GET /api/config/my） */
data class UserServerConfig(
    val webhookUrl: String,
    val webhookType: String,
    val webhookSecret: String,
    val webhookKeywords: String,
    val llmApiUrl: String,
    val llmApiKey: String,
    val llmModel: String,
    val hasWebhook: Boolean,
    val hasLlm: Boolean,
) {
    companion object {
        fun fromJson(json: Map<String, Any?>): UserServerConfig = UserServerConfig(
            webhookUrl = (json["webhook_url"] ?: "").toString(),
            webhookType = (json["webhook_type"] ?: "dingtalk").toString(),
            webhookSecret = (json["webhook_secret"] ?: "").toString(),
            webhookKeywords = (json["webhook_keywords"] ?: "").toString(),
            llmApiUrl = (json["llm_api_url"] ?: "").toString(),
            llmApiKey = (json["llm_api_key"] ?: "").toString(),
            llmModel = (json["llm_model"] ?: "").toString(),
            hasWebhook = json["has_webhook"] == true,
            hasLlm = json["has_llm"] == true,
        )
    }
}

/** 应用更新策略（GET /api/app/version，免登录，数据存 sys_config） */
data class AppVersionInfo(
    val latestVersion: String,
    val minSupportVersion: String,
    val title: String,
    val content: String,
    val downloadUrl: String,
    val forceEnabled: Boolean,
) {
    companion object {
        fun fromJson(json: Map<String, Any?>): AppVersionInfo = AppVersionInfo(
            latestVersion = (json["latest_version"] ?: "").toString(),
            minSupportVersion = (json["min_support_version"] ?: "").toString(),
            title = (json["title"] ?: "").toString(),
            content = (json["content"] ?: "").toString(),
            downloadUrl = (json["download_url"] ?: "").toString(),
            forceEnabled = json["force_enabled"] == true,
        )
    }
}
