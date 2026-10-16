import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'asr_model_manager.dart';
import 'speech_engine.dart';

/// 原生端侧语音识别服务（路线1「共生方案」的 Dart 侧入口）。
///
/// 音频采集与 ASR 推理全部下沉到 Android 原生层（Kotlin + sherpa-onnx），
/// Flutter 只通过 MethodChannel 发起控制指令并接收识别结果回调。
///
/// 模型文件不内置 APK，由 [AsrModelManager] 在首次启动时后台下载到应用私有目录。
class NativeAsrService implements SpeechEngine {
  static const _channel = MethodChannel('com.zbaiquan.memoremind/asr');

  bool _listening = false;
  void Function(String text, bool isFinal)? _onResult;

  @override
  String? lastFailureReason;

  @override
  bool get isListening => _listening;

  NativeAsrService() {
    // 接收原生层回传的识别结果
    _channel.setMethodCallHandler(_handleNativeCall);
  }

  Future<dynamic> _handleNativeCall(MethodCall call) async {
    if (call.method == 'onResult') {
      final text = call.arguments['text'] as String? ?? '';
      final isFinal = call.arguments['isFinal'] as bool? ?? false;
      _onResult?.call(text, isFinal);
    }
    return null;
  }

  @override
  Future<bool> ensureAvailable() async {
    lastFailureReason = null;
    try {
      // 1) 检查/下载模型文件（不内置 APK，首次启动后台下载）
      final ready = await AsrModelManager.isReady();
      if (!ready) {
        debugPrint('[ASR-native] 模型未就绪，开始下载...');
        final ok = await AsrModelManager.downloadMissing();
        if (!ok) {
          lastFailureReason = '语音模型下载失败，请检查网络后重试';
          return false;
        }
      }

      // 2) 通知原生层初始化识别器
      final modelDir = await AsrModelManager.getModelDir();
      final ok = await _channel.invokeMethod<bool>('ensureAvailable', {
        'modelDir': modelDir,
      });
      if (ok != true) {
        lastFailureReason = '原生识别器初始化失败';
        return false;
      }
      debugPrint('[ASR-native] 初始化完成');
      return true;
    } catch (e) {
      lastFailureReason = '端侧识别初始化异常: $e';
      debugPrint('[ASR-native] 初始化异常: $e');
      return false;
    }
  }

  @override
  Future<void> start({
    required void Function(String text, bool isFinal) onResult,
  }) async {
    _onResult = onResult;
    final modelDir = await AsrModelManager.getModelDir();
    final ok = await _channel.invokeMethod<bool>('start', {'modelDir': modelDir});
    if (ok != true) {
      throw StateError('原生识别启动失败（可能模型未就绪或麦克风权限未授予）');
    }
    _listening = true;
  }

  @override
  Future<void> stop() async {
    _listening = false;
    await _channel.invokeMethod('stop');
  }

  @override
  Future<void> cancel() async {
    _listening = false;
    await _channel.invokeMethod('cancel');
  }
}
