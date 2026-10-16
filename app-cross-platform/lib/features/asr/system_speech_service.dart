import 'package:flutter/foundation.dart';
import 'package:speech_to_text/speech_recognition_result.dart';
import 'package:speech_to_text/speech_to_text.dart';

import 'speech_engine.dart';

/// 基于系统语音识别（RecognitionService）的语音录入服务
class SystemSpeechService implements SpeechEngine {
  SystemSpeechService([SpeechToText? speech]) : _speech = speech ?? SpeechToText();

  final SpeechToText _speech;
  bool _available = false;

  @override
  String? lastFailureReason;

  @override
  bool get isListening => _speech.isListening;

  /// 初始化并申请麦克风权限，返回是否可用
  @override
  Future<bool> ensureAvailable() async {
    if (_available) return true;
    lastFailureReason = null;
    try {
      final permBefore = await _speech.hasPermission;
      debugPrint('[ASR] 准备初始化，当前麦克风权限: hasPermission=$permBefore');

      _available = await _speech.initialize(
        onError: (e) {
          debugPrint(
              '[ASR] 识别错误回调: errorMsg=${e.errorMsg}, permanent=${e.permanent}');
        },
        onStatus: (status) {
          debugPrint('[ASR] 识别状态回调: status=$status');
        },
      );

      final permAfter = await _speech.hasPermission;
      final pluginError = _speech.lastError?.errorMsg;
      debugPrint(
          '[ASR] 初始化结果: available=$_available, hasPermission=$permAfter, '
          'isAvailable=${_speech.isAvailable}, lastError=$pluginError');

      if (!_available) {
        // initialize=false 有两种完全不同的根因，必须区分展示：
        // 1) 权限没给（hasPermission=false）——才是真正的麦克风权限问题
        // 2) 权限已给但系统无可用 RecognitionService——与麦克风无关，
        //    常见于国行 OPPO/ColorOS 未内置可被三方调用的语音识别服务
        if (!permAfter) {
          lastFailureReason = '麦克风权限未授予（hasPermission=false）';
        } else {
          lastFailureReason =
              '麦克风权限已授予，但系统语音识别服务不可用（无 RecognitionService）'
              '${pluginError != null ? '，插件错误码: $pluginError' : ''}';
        }
      }
    } catch (e) {
      _available = false;
      lastFailureReason = '初始化异常: $e';
      debugPrint('[ASR] initialize 抛出异常: $e');
    }
    return _available;
  }

  @override
  Future<void> start({
    required void Function(String text, bool isFinal) onResult,
  }) async {
    debugPrint('[ASR] 开始监听 listen()');
    await _speech.listen(
      listenOptions: SpeechListenOptions(
        localeId: 'zh_CN',
        partialResults: true,
        cancelOnError: true,
        listenMode: ListenMode.dictation,
      ),
      onResult: (SpeechRecognitionResult result) {
        debugPrint(
            '[ASR] 识别结果: final=${result.finalResult}, words=${result.recognizedWords}');
        onResult(result.recognizedWords, result.finalResult);
      },
    );
  }

  @override
  Future<void> stop() async {
    debugPrint('[ASR] 主动停止 stop()');
    await _speech.stop();
  }

  @override
  Future<void> cancel() => _speech.cancel();
}
