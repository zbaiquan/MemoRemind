import 'system_speech_service.dart';
import 'sherpa_speech_service.dart';

/// 语音识别引擎类型
enum SpeechEngineType {
  /// 端侧离线识别（sherpa-onnx，无需联网、不依赖系统服务）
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

/// 按类型创建语音识别引擎
SpeechEngine createSpeechEngine(SpeechEngineType type) {
  switch (type) {
    case SpeechEngineType.onnx:
      return SherpaOnnxSpeechService();
    case SpeechEngineType.system:
      return SystemSpeechService();
  }
}
