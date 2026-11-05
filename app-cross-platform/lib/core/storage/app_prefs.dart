import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../config/app_config.dart';

/// 轻量本地偏好：非敏感配置（服务器地址、主题等）
class AppPrefs {
  AppPrefs(this._prefs);

  final SharedPreferences _prefs;

  static const _kBaseUrl = 'base_url';
  static const _kThemeMode = 'theme_mode';

  // ---- 应用内更新偏好 ----
  static const _kUpdateSkipVersion = 'update_skip_version';
  static const _kUpdateNoRemind = 'update_no_remind';
  static const _kUpdateLastCheck = 'update_last_check_ms';
  static const _kUpdateForceBypassDate = 'update_force_bypass_date';

  // ---- 语音识别引擎 ----
  static const _kSpeechEngine = 'speech_engine';

  // ---- 登录凭据记忆开关（凭据本体在 SecureStore 加密存储） ----
  static const _kRememberCredentials = 'remember_credentials';

  /// 后端地址，统一去掉结尾的斜杠
  String get baseUrl {
    final raw = _prefs.getString(_kBaseUrl);
    if (raw == null || raw.trim().isEmpty) return AppConfig.defaultBaseUrl;
    return _normalize(raw);
  }

  Future<void> setBaseUrl(String value) =>
      _prefs.setString(_kBaseUrl, _normalize(value));

  /// 是否仍为默认地址（用于提示用户先确认服务器地址）
  bool get usingDefaultBaseUrl => _prefs.getString(_kBaseUrl) == null;

  ThemeMode get themeMode {
    switch (_prefs.getString(_kThemeMode)) {
      case 'light':
        return ThemeMode.light;
      case 'dark':
        return ThemeMode.dark;
      default:
        return ThemeMode.system;
    }
  }

  Future<void> setThemeMode(ThemeMode mode) =>
      _prefs.setString(_kThemeMode, mode.name);

  // ---- 应用内更新偏好 ----

  /// 用户选择「跳过此版本」的版本号（形如 `1.0.6`）；空表示未跳过
  String? get updateSkipVersion => _prefs.getString(_kUpdateSkipVersion);

  Future<void> setUpdateSkipVersion(String? version) => version == null
      ? _prefs.remove(_kUpdateSkipVersion)
      : _prefs.setString(_kUpdateSkipVersion, version);

  /// 用户选择「不再提醒更新」
  bool get updateNoRemind => _prefs.getBool(_kUpdateNoRemind) ?? false;

  Future<void> setUpdateNoRemind(bool value) =>
      _prefs.setBool(_kUpdateNoRemind, value);

  /// 上次检查更新的时间戳（毫秒），0 表示从未检查
  int get updateLastCheckMs => _prefs.getInt(_kUpdateLastCheck) ?? 0;

  Future<void> setUpdateLastCheckMs(int ms) =>
      _prefs.setInt(_kUpdateLastCheck, ms);

  /// 「临时跳过强制更新」的日期（`yyyy-MM-dd`）；等于今天则本次忽略强制更新。
  /// 由强制更新弹窗标题连点 7 次手动触发，仅当日有效、跨天自动失效（逃生口）。
  String? get updateForceBypassDate => _prefs.getString(_kUpdateForceBypassDate);

  Future<void> setUpdateForceBypassDate(String? date) => date == null
      ? _prefs.remove(_kUpdateForceBypassDate)
      : _prefs.setString(_kUpdateForceBypassDate, date);

  // ---- 语音识别引擎 ----

  /// 语音识别引擎：'native'（原生端侧离线，模型按需下载）/ 'onnx'（Flutter 端侧，
  /// 模型内置，已弃用）/ 'system'（系统识别）。
  /// 默认 'native'：模型不内置 APK，体积更小；首次使用时后台下载模型。
  /// 历史 'onnx' 选择自动迁移到 'native'（模型已移出 APK，onnx 回退引擎不可用）。
  String get speechEngine {
    final stored = _prefs.getString(_kSpeechEngine);
    if (stored == null) return 'native';
    if (stored == 'onnx') return 'native';
    return stored;
  }

  Future<void> setSpeechEngine(String engine) =>
      _prefs.setString(_kSpeechEngine, engine);

  // ---- 登录凭据记忆 ----

  bool get rememberCredentials =>
      _prefs.getBool(_kRememberCredentials) ?? false;

  Future<void> setRememberCredentials(bool value) =>
      _prefs.setBool(_kRememberCredentials, value);

  /// 规范化：去掉结尾斜杠；未写协议时默认补 `http://`
  /// （本应用对接用户自建服务，允许运行期填写 IPv6 / 局域网地址）
  static String _normalize(String url) {
    var v = url.trim();
    while (v.endsWith('/')) {
      v = v.substring(0, v.length - 1);
    }
    if (v.isNotEmpty && !v.contains('://')) {
      v = 'http://$v';
    }
    return v;
  }
}
