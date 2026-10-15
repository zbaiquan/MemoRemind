import '../../core/network/api_client.dart';
import '../../core/network/api_exception.dart';
import '../models/user.dart';

/// 注册结果
class RegisterResult {
  const RegisterResult({required this.needVerify, this.token, this.message});

  final bool needVerify;
  final String? token;
  final String? message;
}

class AuthRepository {
  AuthRepository(this._api);

  final ApiClient _api;

  /// 获取注册/验证相关配置（无需登录）
  Future<AuthConfig> fetchAuthConfig() async {
    final r = await _api.get('/api/auth/config');
    return AuthConfig.fromJson(ApiClient.dataMap(r));
  }

  /// 登录：后端在 JSON 模式下直接返回会话令牌
  Future<String> login({
    required String username,
    required String password,
  }) async {
    final r = await _api.postForm('/login', {
      'username': username,
      'password': password,
    });
    ApiClient.ensureSuccess(r);
    final token = (ApiClient.bodyMap(r)['token'] ?? '').toString();
    if (token.isEmpty) {
      throw ApiException(message: '登录失败：服务器未返回会话令牌');
    }
    return token;
  }

  /// 注册：可能直接返回令牌，也可能需要邮箱验证
  Future<RegisterResult> register({
    required String username,
    required String email,
    required String password,
  }) async {
    final r = await _api.postForm('/register', {
      'username': username,
      'email': email,
      'password': password,
    });
    ApiClient.ensureSuccess(r);
    final body = ApiClient.bodyMap(r);
    return RegisterResult(
      needVerify: body['need_verify'] == true,
      token: body['token']?.toString(),
      message: body['message']?.toString(),
    );
  }

  Future<UserModel> me() async {
    final r = await _api.get('/api/auth/me');
    return UserModel.fromJson(ApiClient.dataMap(r));
  }

  Future<void> logout() async {
    try {
      await _api.postForm('/logout', const {});
    } on ApiException {
      // 登出失败不应阻塞本地清理
    }
  }
}
