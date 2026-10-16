import 'dart:async';
import 'dart:io' show Platform;

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:ota_update/ota_update.dart';
import 'package:package_info_plus/package_info_plus.dart';

import '../../core/config/app_config.dart';
import '../../core/providers.dart';
import 'update_service.dart';

/// 更新流程的阶段
enum UpdatePhase {
  idle, // 未检查 / 已重置
  checking, // 正在检查
  available, // 发现新版本
  upToDate, // 已是最新
  downloading, // 下载中
  installing, // 已触发安装
  failed, // 检查或下载失败
}

@immutable
class UpdateState {
  const UpdateState({
    this.phase = UpdatePhase.idle,
    this.release,
    this.progress = 0,
    this.message,
  });

  final UpdatePhase phase;
  final AppRelease? release;

  /// 下载进度 0..1
  final double progress;

  /// 失败原因 / 提示文案
  final String? message;

  UpdateState copyWith({
    UpdatePhase? phase,
    AppRelease? release,
    double? progress,
    String? message,
    bool clearMessage = false,
  }) {
    return UpdateState(
      phase: phase ?? this.phase,
      release: release ?? this.release,
      progress: progress ?? this.progress,
      message: clearMessage ? null : (message ?? this.message),
    );
  }
}

final updateServiceProvider = Provider<UpdateService>((ref) => UpdateService());

final updateProvider =
    NotifierProvider<UpdateController, UpdateState>(UpdateController.new);

/// 应用内更新控制器：检查 / 下载 / 安装，并持久化「跳过版本」「不再提醒」。
class UpdateController extends Notifier<UpdateState> {
  StreamSubscription<OtaEvent>? _sub;

  @override
  UpdateState build() {
    ref.onDispose(() => _sub?.cancel());
    return const UpdateState();
  }

  /// 检查更新。返回「存在更新」时的版本信息，否则返回 null（无更新或检测失败）。
  Future<AppRelease?> check() async {
    state = const UpdateState(phase: UpdatePhase.checking);
    await ref
        .read(appPrefsProvider)
        .setUpdateLastCheckMs(DateTime.now().millisecondsSinceEpoch);

    final release = await ref.read(updateServiceProvider).fetchLatest();
    if (release == null) {
      state = const UpdateState(phase: UpdatePhase.idle);
      return null;
    }

    final current = await _currentVersion();
    if (compareVersions(release.version, current) > 0) {
      state = UpdateState(phase: UpdatePhase.available, release: release);
      return release;
    }
    state = const UpdateState(phase: UpdatePhase.upToDate);
    return null;
  }

  /// 启动时静默检查：遵守「不再提醒」与最小检查间隔；需要提醒的版本才返回。
  /// 任何失败都静默返回 null，不阻塞 App 业务。
  Future<AppRelease?> checkOnStartup() async {
    final prefs = ref.read(appPrefsProvider);
    if (prefs.updateNoRemind) return null;

    final elapsed =
        DateTime.now().millisecondsSinceEpoch - prefs.updateLastCheckMs;
    if (elapsed < AppConfig.autoUpdateCheckInterval.inMilliseconds) return null;

    final release = await check();
    if (release == null) return null;
    if (prefs.updateSkipVersion == release.version) return null;
    return release;
  }

  /// 下载并触发系统安装
  Future<void> startDownload() async {
    final release = state.release;
    if (release == null) return;

    if (!kIsWeb && !Platform.isAndroid) {
      state = state.copyWith(
        phase: UpdatePhase.failed,
        message: '当前平台暂不支持应用内更新',
      );
      return;
    }

    await _sub?.cancel();
    state = state.copyWith(
      phase: UpdatePhase.downloading,
      progress: 0,
      clearMessage: true,
    );

    _sub = ref.read(updateServiceProvider).downloadAndInstall(release).listen(
      (event) {
        switch (event.status) {
          case OtaStatus.DOWNLOADING:
            final p = double.tryParse(event.value ?? '') ?? 0;
            state = state.copyWith(
              phase: UpdatePhase.downloading,
              progress: (p / 100).clamp(0.0, 1.0).toDouble(),
            );
          case OtaStatus.INSTALLING:
          case OtaStatus.INSTALLATION_DONE:
            state = state.copyWith(phase: UpdatePhase.installing);
          case OtaStatus.CANCELED:
            state = state.copyWith(phase: UpdatePhase.available);
          case OtaStatus.ALREADY_RUNNING_ERROR:
          case OtaStatus.INSTALLATION_ERROR:
          case OtaStatus.PERMISSION_NOT_GRANTED_ERROR:
          case OtaStatus.DOWNLOAD_ERROR:
          case OtaStatus.CHECKSUM_ERROR:
          case OtaStatus.INTERNAL_ERROR:
            state = state.copyWith(
              phase: UpdatePhase.failed,
              message: _errorText(event),
            );
        }
      },
      onError: (Object e) {
        state = state.copyWith(
          phase: UpdatePhase.failed,
          message: '更新失败：$e',
        );
      },
    );
  }

  /// 取消当前下载
  Future<void> cancelDownload() async {
    await ref.read(updateServiceProvider).cancel();
  }

  /// 跳过指定版本（不再针对该版本弹窗提醒）
  Future<void> skipVersion(String version) =>
      ref.read(appPrefsProvider).setUpdateSkipVersion(version);

  /// 不再提醒任何更新
  Future<void> setNoRemind(bool value) =>
      ref.read(appPrefsProvider).setUpdateNoRemind(value);

  Future<String> _currentVersion() async {
    try {
      return (await PackageInfo.fromPlatform()).version;
    } catch (_) {
      return AppInfo.version;
    }
  }

  String _errorText(OtaEvent event) {
    switch (event.status) {
      case OtaStatus.PERMISSION_NOT_GRANTED_ERROR:
        return '缺少安装权限：请在系统设置中允许本应用「安装未知来源应用」';
      case OtaStatus.CHECKSUM_ERROR:
        return '安装包校验失败（文件损坏或不完整），请重试';
      case OtaStatus.DOWNLOAD_ERROR:
        return '下载失败，请检查网络后重试';
      case OtaStatus.INSTALLATION_ERROR:
        return '安装失败，请重试';
      case OtaStatus.ALREADY_RUNNING_ERROR:
        return '已有更新任务在进行中';
      case OtaStatus.INTERNAL_ERROR:
        return '更新出错：${event.value ?? '未知原因'}';
      default:
        return '更新失败：${event.value ?? '未知原因'}';
    }
  }
}
