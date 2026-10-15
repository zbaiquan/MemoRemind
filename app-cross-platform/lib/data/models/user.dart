/// 当前登录用户信息
class UserModel {
  const UserModel({
    required this.id,
    required this.username,
    this.email,
    this.isAdmin = false,
    this.isVerified = false,
    this.isActive = true,
  });

  final int id;
  final String username;
  final String? email;
  final bool isAdmin;
  final bool isVerified;
  final bool isActive;

  factory UserModel.fromJson(Map<String, dynamic> json) => UserModel(
        id: (json['id'] as num?)?.toInt() ?? 0,
        username: (json['username'] ?? '').toString(),
        email: json['email']?.toString(),
        isAdmin: json['is_admin'] == true,
        isVerified: json['is_verified'] == true,
        isActive: json['is_active'] != false,
      );
}

/// 认证相关配置（注册开放与否、是否强制邮箱验证）
class AuthConfig {
  const AuthConfig({
    required this.allowPublicRegistration,
    required this.requireEmailVerification,
  });

  final bool allowPublicRegistration;
  final bool requireEmailVerification;

  static const AuthConfig fallback = AuthConfig(
    allowPublicRegistration: true,
    requireEmailVerification: false,
  );

  factory AuthConfig.fromJson(Map<String, dynamic> json) => AuthConfig(
        allowPublicRegistration: json['allow_public_registration'] != false,
        requireEmailVerification: json['require_email_verification'] == true,
      );
}
