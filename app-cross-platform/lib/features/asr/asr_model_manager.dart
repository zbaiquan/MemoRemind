import 'dart:developer' as developer;
import 'dart:io';

import 'package:dio/dio.dart';
import 'package:path_provider/path_provider.dart';

import '../../core/config/app_config.dart';

/// 端侧语音识别模型文件管理器（路线1：模型不内置 APK，首次使用按需下载）。
///
/// 职责：
/// 1. 确定模型在设备上的存储目录（应用支持目录）
/// 2. 校验模型文件是否完整存在
/// 3. 按需下载缺失的模型文件
/// 4. 下载进度回调（供 UI 展示）
///
/// 下载失败时不再静默返回 false：会把具体原因写入 [lastError] 并打印
/// 带 `[ASR]` 前缀的日志，方便用 logcat 过滤定位（HTTP 404 = 资源未部署，
/// 而非用户网络问题）。
class AsrModelManager {
  AsrModelManager._();

  /// 最近一次下载失败原因（供界面提示）；成功或未开始下载时为 null
  static String? lastError;

  /// 模型存储目录（应用支持目录下的 asr-model 子目录）
  static Future<String> getModelDir() async {
    final supportDir = await getApplicationSupportDirectory();
    final dir = Directory('${supportDir.path}/asr-model');
    if (!dir.existsSync()) dir.createSync(recursive: true);
    return dir.path;
  }

  /// 检查模型文件是否完整就绪
  static Future<bool> isReady() async {
    final dir = await getModelDir();
    for (final name in AppConfig.asrModelFiles) {
      final file = File('$dir/$name');
      if (!file.existsSync() || file.lengthSync() <= 0) {
        developer.log('[ASR] 模型文件缺失或为空: $name', name: 'ASR');
        return false;
      }
      // 大小校验（容许 ±2% 误差，避免精确字节数硬编码过时）
      final expected = AppConfig.asrModelExpectedSizes[name] ?? 0;
      if (expected > 0) {
        final actual = file.lengthSync();
        if (actual < expected * 0.98 || actual > expected * 1.02) {
          developer.log(
            '[ASR] 模型文件大小异常: $name, actual=$actual, expected=$expected',
            name: 'ASR',
          );
          return false;
        }
      }
    }
    return true;
  }

  /// 下载所有缺失的模型文件。[onProgress] 回调总进度 0.0~1.0。
  /// 返回是否全部下载成功；失败原因见 [lastError] 与 `[ASR]` 日志。
  static Future<bool> downloadMissing({
    void Function(double progress)? onProgress,
  }) async {
    lastError = null;
    final dir = await getModelDir();
    final dio = Dio(BaseOptions(
      connectTimeout: const Duration(seconds: 15),
      receiveTimeout: const Duration(minutes: 5), // 26MB 模型，放宽超时
    ));

    try {
      final totalFiles = AppConfig.asrModelFiles.length;
      var completed = 0;

      for (final name in AppConfig.asrModelFiles) {
        final file = File('$dir/$name');
        if (file.existsSync() && file.lengthSync() > 0) {
          completed++;
          onProgress?.call(completed / totalFiles);
          continue;
        }

        final url = '${AppConfig.asrModelBaseUrl}$name';
        developer.log('[ASR] 开始下载 $name <- $url', name: 'ASR');
        try {
          await dio.download(
            url,
            file.path,
            onReceiveProgress: (received, total) {
              if (total <= 0) return;
              // 当前文件进度折算到总进度
              final fileProgress = received / total;
              final overall = (completed + fileProgress) / totalFiles;
              onProgress?.call(overall.clamp(0.0, 1.0));
            },
          );
        } on DioException catch (e) {
          final status = e.response?.statusCode;
          lastError = status != null
              ? 'HTTP $status（模型资源未部署或不可匿名访问）'
              : '网络异常 ${e.type.name}';
          developer.log(
            '[ASR] 下载失败 $name: $lastError, url=$url',
            name: 'ASR',
            error: e,
          );
          return false;
        }
        completed++;
        onProgress?.call(completed / totalFiles);
      }

      final ready = await isReady();
      if (!ready) {
        lastError = '下载完成但文件校验未通过（大小与预期不符）';
        developer.log('[ASR] $lastError', name: 'ASR');
      }
      return ready;
    } catch (e, s) {
      lastError = '下载异常: $e';
      developer.log('[ASR] $lastError', name: 'ASR', error: e, stackTrace: s);
      return false;
    } finally {
      dio.close();
    }
  }
}
