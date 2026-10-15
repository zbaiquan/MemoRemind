import 'package:flutter_secure_storage/flutter_secure_storage.dart';

/// 凭证安全存储：基于 Android Keystore 加密（AES-GCM + RSA 密钥包裹），
/// 用于保存会话令牌等敏感数据，绝不落盘明文。
class SecureStore {
  SecureStore([FlutterSecureStorage? storage])
      : _storage = storage ?? const FlutterSecureStorage();

  final FlutterSecureStorage _storage;

  static const _kSessionToken = 'session_token';

  Future<String?> readToken() async {
    try {
      return await _storage.read(key: _kSessionToken);
    } catch (_) {
      return null;
    }
  }

  Future<void> writeToken(String token) =>
      _storage.write(key: _kSessionToken, value: token);

  Future<void> clearToken() => _storage.delete(key: _kSessionToken);
}
