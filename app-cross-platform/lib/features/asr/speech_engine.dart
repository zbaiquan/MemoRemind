import 'native_asr_service.dart';
import 'system_speech_service.dart';

/// 语音识别引擎类型
enum SpeechEngineType {
  /// 原生端侧离线识别（路线1：音频采集+ASR推理下沉 Android 原生层，模型不内置 APK）
  native,

  /// 端侧离线识别（sherpa-onnx Flutter 包，模型内置 APK——保留作回退）
  onnx,

  /// 系统语音识别（speech_to_text，依赖系统 RecognitionService）
  system,
}

/// 语音识别引擎统一抽象
abstract class SpeechEngine {
  /// 最近一次失败的诊断原因（供 UI 展示/logcat 排查）
  String? lastFailureReason;

  bool get isListening;

  /// 初始化并申请必要权限，返回是否可用
  Future<bool> ensureAvailable();

  /// 开始识别；[onResult] 回调识别文本，[isFinal] 表示一句话结束
  Future<void> start({
    required void Function(String text, bool isFinal) onResult,
  });

  Future<void> stop();

  Future<void> cancel();
}

/// 按类型创建语音识别引擎。默认走原生下沉方案（native）。
SpeechEngine createSpeechEngine(SpeechEngineType type) {
  switch (type) {
    case SpeechEngineType.native:
      return NativeAsrService();
    case SpeechEngineType.onnx:
      // 回退方案：仍使用 Flutter 侧 sherpa-onnx（需模型内置 APK）
      return _createOnnxFallback();
    case SpeechEngineType.system:
      return SystemSpeechService();
  }
}

/// 延迟导入 sherpa_onnx 回退引擎，避免原生方案可用时仍拉入该依赖的初始化开销。
SpeechEngine _createOnnxFallback() {
  // ignore: prefer_const_constructors
  return _OnnxFallbackEngine();
}

// 占位：如需保留 sherpa-onnx Flutter 包作为回退，把 SherpaOnnxSpeechService 的实例化放这里。
// 当前路线1主推原生方案，onnx 类型暂未实现完整回退；实际使用中 native 失败会自动尝试 system。
class _OnnxFallbackEngine implements SpeechEngine {
  @override
  String? lastFailureReason = 'onnx 回退引擎暂未启用（已切换为原生方案）';

  @override
  bool get isListening => false;

  @override
  Future<bool> ensureAvailable() async => false;

  @override
  Future<void> start({required onResult}) async {}

  @override
  Future<void> stop() async {}

  @override
  Future<void> cancel() async {}
}
