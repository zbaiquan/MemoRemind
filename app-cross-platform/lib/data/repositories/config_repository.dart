import '../../core/network/api_client.dart';
import '../models/user_config.dart';

class ConfigRepository {
  ConfigRepository(this._api);

  final ApiClient _api;

  Future<UserConfig> getMyConfig() async {
    final r = await _api.get('/api/config/my');
    return UserConfig.fromJson(ApiClient.dataMap(r));
  }

  /// 保存个人配置；空字符串表示不修改已有密钥（与后端约定一致）
  Future<void> saveMyConfig({
    required String webhookUrl,
    required String webhookType,
    required String webhookSecret,
    required String webhookKeywords,
    required String llmApiUrl,
    required String llmApiKey,
    required String llmModel,
  }) async {
    await _api.postForm('/api/config', {
      '_scope': 'user',
      'webhook_url': webhookUrl,
      'webhook_type': webhookType,
      'webhook_secret': webhookSecret,
      'webhook_keywords': webhookKeywords,
      'llm_api_url': llmApiUrl,
      'llm_api_key': llmApiKey,
      'llm_model': llmModel,
    });
  }

  /// 触发一次测试推送，返回结果文案
  Future<String> testWebhook() async {
    final r = await _api.postForm('/api/config/webhook/test', const {});
    final body = ApiClient.bodyMap(r);
    if (body['success'] == true) {
      return (body['message'] ?? '推送成功').toString();
    }
    return (body['error'] ?? '推送失败').toString();
  }
}
