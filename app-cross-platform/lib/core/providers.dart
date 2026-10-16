import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:package_info_plus/package_info_plus.dart';

import '../data/repositories/auth_repository.dart';
import '../data/repositories/config_repository.dart';
import '../data/repositories/reminder_repository.dart';
import '../data/repositories/timeline_repository.dart';
import '../features/asr/speech_engine.dart';
import 'config/app_config.dart';
import 'network/api_client.dart';
import 'storage/app_prefs.dart';
import 'storage/secure_store.dart';

/// 本地偏好（需在 main() 中以真实实例 override）
final appPrefsProvider = Provider<AppPrefs>(
  (ref) => throw UnimplementedError('appPrefsProvider 必须在 main 中 override'),
);

final secureStoreProvider = Provider<SecureStore>((ref) => SecureStore());

final apiClientProvider = Provider<ApiClient>(
  (ref) => ApiClient(
    ref.watch(appPrefsProvider),
    ref.watch(secureStoreProvider),
  ),
);

final authRepositoryProvider = Provider<AuthRepository>(
  (ref) => AuthRepository(ref.watch(apiClientProvider)),
);

final reminderRepositoryProvider = Provider<ReminderRepository>(
  (ref) => ReminderRepository(ref.watch(apiClientProvider)),
);

final timelineRepositoryProvider = Provider<TimelineRepository>(
  (ref) => TimelineRepository(ref.watch(apiClientProvider)),
);

final configRepositoryProvider = Provider<ConfigRepository>(
  (ref) => ConfigRepository(ref.watch(apiClientProvider)),
);

/// 服务器地址（运行时可变，修改后所有请求即时生效）
class BaseUrlController extends Notifier<String> {
  @override
  String build() => ref.read(appPrefsProvider).baseUrl;

  Future<void> update(String url) async {
    await ref.read(appPrefsProvider).setBaseUrl(url);
    state = ref.read(appPrefsProvider).baseUrl;
  }
}

final baseUrlProvider =
    NotifierProvider<BaseUrlController, String>(BaseUrlController.new);

/// 主题模式
class ThemeModeController extends Notifier<ThemeMode> {
  @override
  ThemeMode build() => ref.read(appPrefsProvider).themeMode;

  Future<void> update(ThemeMode mode) async {
    await ref.read(appPrefsProvider).setThemeMode(mode);
    state = mode;
  }
}

final themeModeProvider =
    NotifierProvider<ThemeModeController, ThemeMode>(ThemeModeController.new);

/// 服务器默认地址提示
final usingDefaultBaseUrlProvider = Provider<bool>(
  (ref) => ref.watch(appPrefsProvider).usingDefaultBaseUrl,
);

/// 语音识别引擎类型（持久化到 AppPrefs，修改后即时生效）
class SpeechEngineTypeController extends Notifier<SpeechEngineType> {
  @override
  SpeechEngineType build() {
    final stored = ref.read(appPrefsProvider).speechEngine;
    switch (stored) {
      case 'system':
        return SpeechEngineType.system;
      case 'onnx':
        // 向后兼容：旧用户选择过 onnx 的保留其选择
        return SpeechEngineType.onnx;
      default:
        // 新默认：原生下沉方案（模型不内置 APK，体积更小）
        return SpeechEngineType.native;
    }
  }

  Future<void> update(SpeechEngineType type) async {
    await ref.read(appPrefsProvider).setSpeechEngine(type.name);
    state = type;
  }
}

final speechEngineTypeProvider =
    NotifierProvider<SpeechEngineTypeController, SpeechEngineType>(
        SpeechEngineTypeController.new);

/// 当前启用的语音识别引擎实例（随引擎类型切换重建）
final speechEngineProvider = Provider<SpeechEngine>(
  (ref) => createSpeechEngine(ref.watch(speechEngineTypeProvider)),
);

/// 应用信息
class AppInfo {
  static const String version = '1.0.3';
  static const String name = AppConfig.appName;
}

/// 安装包真实版本（读自系统，形如 `1.0.5+12`）；读取失败时回退到 [AppInfo.version]
final appVersionProvider = FutureProvider<String>((ref) async {
  try {
    final info = await PackageInfo.fromPlatform();
    final build = info.buildNumber.isEmpty ? '' : '+${info.buildNumber}';
    return '${info.version}$build';
  } catch (_) {
    return AppInfo.version;
  }
});
