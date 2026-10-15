import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../config/app_config.dart';

/// 轻量本地偏好：非敏感配置（服务器地址、主题等）
class AppPrefs {
  AppPrefs(this._prefs);

  final SharedPreferences _prefs;

  static const _kBaseUrl = 'base_url';
  static const _kThemeMode = 'theme_mode';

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
