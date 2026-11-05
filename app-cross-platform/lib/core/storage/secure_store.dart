import 'package:flutter_secure_storage/flutter_secure_storage.dart';

/// 凭证安全存储：基于 Android Keystore 加密（AES-GCM + RSA 密钥包裹），
/// 用于保存会话令牌等敏感数据，绝不落盘明文。
class SecureStore {
  SecureStore([FlutterSecureStorage? storage])
      : _storage = storage ?? const FlutterSecureStorage();

  final FlutterSecureStorage _storage;

  static const _kSessionToken = 'session_token';
  static const _kSavedUsername = 'saved_username';
  static const _kSavedPassword = 'saved_password';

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

  /// 「记住账号密码」：账号与密码同样经 Keystore 加密，不落盘明文
  Future<String?> readSavedUsername() async {
    try {
      return await _storage.read(key: _kSavedUsername);
    } catch (_) {
      return null;
    }
  }

  Future<String?> readSavedPassword() async {
    try {
      return await _storage.read(key: _kSavedPassword);
    } catch (_) {
      return null;
    }
  }

  Future<void> writeSavedCredentials({
    required String username,
    required String password,
  }) async {
    await _storage.write(key: _kSavedUsername, value: username);
    await _storage.write(key: _kSavedPassword, value: password);
  }

  Future<void> clearSavedCredentials() async {
    await _storage.delete(key: _kSavedUsername);
    await _storage.delete(key: _kSavedPassword);
  }
}
