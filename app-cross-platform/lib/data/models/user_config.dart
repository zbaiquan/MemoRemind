/// 个人配置（WebHook / LLM），与后端 /api/config/my 对齐
class UserConfig {
  const UserConfig({
    this.webhookUrl = '',
    this.webhookType = 'dingtalk',
    this.webhookSecret = '',
    this.webhookKeywords = '',
    this.llmApiUrl = '',
    this.llmApiKey = '',
    this.llmModel = '',
    this.hasWebhook = false,
    this.hasLlm = false,
  });

  final String webhookUrl;
  final String webhookType;
  final String webhookSecret;
  final String webhookKeywords;
  final String llmApiUrl;
  final String llmApiKey;
  final String llmModel;

  /// 服务端是否已保存 WebHook / LLM 凭证（密钥不回显）
  final bool hasWebhook;
  final bool hasLlm;

  factory UserConfig.fromJson(Map<String, dynamic> json) => UserConfig(
        webhookUrl: (json['webhook_url'] ?? '').toString(),
        webhookType: (json['webhook_type'] ?? 'dingtalk').toString(),
        webhookSecret: (json['webhook_secret'] ?? '').toString(),
        webhookKeywords: (json['webhook_keywords'] ?? '').toString(),
        llmApiUrl: (json['llm_api_url'] ?? '').toString(),
        llmApiKey: (json['llm_api_key'] ?? '').toString(),
        llmModel: (json['llm_model'] ?? '').toString(),
        hasWebhook: json['has_webhook'] == true,
        hasLlm: json['has_llm'] == true,
      );

  static const webhookTypes = <String, String>{
    'dingtalk': '钉钉',
    'feishu': '飞书',
    'custom': '自定义',
  };
}
