import 'dart:io';

import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';
import 'package:path_provider/path_provider.dart';

import '../../core/config/app_config.dart';

/// 端侧语音识别模型文件管理器（路线1：模型不内置 APK，首次启动后台下载）。
///
/// 职责：
/// 1. 确定模型在设备上的存储目录（应用支持目录）
/// 2. 校验模型文件是否完整存在
/// 3. 按需从 GitHub Release 下载缺失的模型文件
/// 4. 下载进度回调（供 UI 展示）
class AsrModelManager {
  AsrModelManager._();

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
      if (!file.existsSync() || file.lengthSync() <= 0) return false;
      // 大小校验（容许 ±2% 误差，避免精确字节数硬编码过时）
      final expected = AppConfig.asrModelExpectedSizes[name] ?? 0;
      if (expected > 0) {
        final actual = file.lengthSync();
        if (actual < expected * 0.98 || actual > expected * 1.02) {
          debugPrint('[ASR-Model] $name 大小不符: expected≈$expected, actual=$actual');
          return false;
        }
      }
    }
    return true;
  }

  /// 下载所有缺失的模型文件。[onProgress] 回调总进度 0.0~1.0。
  /// 返回是否全部下载成功。
  static Future<bool> downloadMissing({
    void Function(double progress)? onProgress,
  }) async {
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
        debugPrint('[ASR-Model] 下载 $url -> ${file.path}');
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
        completed++;
        onProgress?.call(completed / totalFiles);
      }

      final ok = await isReady();
      if (!ok) {
        debugPrint('[ASR-Model] 下载后校验仍未通过');
      }
      return ok;
    } catch (e) {
      debugPrint('[ASR-Model] 下载失败: $e');
      return false;
    } finally {
      dio.close();
    }
  }
}
