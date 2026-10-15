import 'package:speech_to_text/speech_recognition_result.dart';
import 'package:speech_to_text/speech_to_text.dart';

/// 语音录入服务：基于系统语音识别（端上识别，无需后端 ASR 服务）
class SpeechService {
  SpeechService([SpeechToText? speech]) : _speech = speech ?? SpeechToText();

  final SpeechToText _speech;
  bool _available = false;

  bool get isListening => _speech.isListening;

  /// 初始化并申请麦克风权限，返回是否可用
  Future<bool> ensureAvailable() async {
    if (_available) return true;
    try {
      _available = await _speech.initialize(
        onError: (_) {},
        onStatus: (_) {},
      );
    } catch (_) {
      _available = false;
    }
    return _available;
  }

  Future<void> start({
    required void Function(String text, bool isFinal) onResult,
  }) async {
    await _speech.listen(
      listenOptions: SpeechListenOptions(
        localeId: 'zh_CN',
        partialResults: true,
        cancelOnError: true,
        listenMode: ListenMode.dictation,
      ),
      onResult: (SpeechRecognitionResult result) {
        onResult(result.recognizedWords, result.finalResult);
      },
    );
  }

  Future<void> stop() => _speech.stop();

  Future<void> cancel() => _speech.cancel();
}
