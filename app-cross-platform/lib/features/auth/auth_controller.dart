import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/api_exception.dart';
import '../../core/providers.dart';
import '../../data/models/user.dart';
import '../../data/repositories/auth_repository.dart';

/// 会话状态
class AuthState {
  const AuthState({this.user});

  final UserModel? user;

  bool get isAuthenticated => user != null;
}

final authProvider =
    AsyncNotifierProvider<AuthController, AuthState>(AuthController.new);

/// 认证相关配置（注册开关 / 邮箱验证要求）
final authConfigProvider = FutureProvider<AuthConfig>((ref) async {
  try {
    return await ref.read(authRepositoryProvider).fetchAuthConfig();
  } catch (_) {
    return AuthConfig.fallback;
  }
});

class AuthController extends AsyncNotifier<AuthState> {
  AuthRepository get _repo => ref.read(authRepositoryProvider);

  @override
  Future<AuthState> build() async {
    final store = ref.read(secureStoreProvider);
    final token = await store.readToken();
    if (token == null || token.isEmpty) {
      return const AuthState();
    }
    try {
      final user = await _repo.me();
      return AuthState(user: user);
    } on ApiException catch (e) {
      // 令牌失效则清理；网络异常保留令牌，允许登录页重试
      if (e.isUnauthorized) {
        await store.clearToken();
      }
      return const AuthState();
    }
  }

  Future<void> login({
    required String username,
    required String password,
  }) async {
    final token = await _repo.login(username: username, password: password);
    await ref.read(secureStoreProvider).writeToken(token);
    final user = await _repo.me();
    state = AsyncData(AuthState(user: user));
  }

  /// 返回注册结果，供页面判断是否需要邮箱验证
  Future<RegisterResult> register({
    required String username,
    required String email,
    required String password,
  }) async {
    final result = await _repo.register(
      username: username,
      email: email,
      password: password,
    );
    if (result.token != null && result.token!.isNotEmpty) {
      await ref.read(secureStoreProvider).writeToken(result.token!);
      final user = await _repo.me();
      state = AsyncData(AuthState(user: user));
    }
    return result;
  }

  Future<void> logout() async {
    await _repo.logout();
    await ref.read(secureStoreProvider).clearToken();
    state = const AsyncData(AuthState());
  }

  /// 任意请求遇到 401 时统一清理本地会话
  Future<void> handleUnauthorized() async {
    await ref.read(secureStoreProvider).clearToken();
    state = const AsyncData(AuthState());
  }
}
