import 'dart:async';
import 'dart:io';
import 'dart:typed_data';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart' show rootBundle;
import 'package:path_provider/path_provider.dart';
import 'package:record/record.dart';
import 'package:sherpa_onnx/sherpa_onnx.dart' as sherpa_onnx;

import 'speech_engine.dart';

/// 端侧离线语音识别：sherpa-onnx zipformer2 CTC 中文 int8 模型（约 25MB）。
///
/// 原理：record 插件采集 16kHz 单声道 PCM 流 → 转 Float32 → 喂给
/// sherpa-onnx OnlineRecognizer 流式解码，端点检测（endpoint）作为一句话结束。
/// 不依赖系统 RecognitionService、不依赖 GMS、无需联网。
class SherpaOnnxSpeechService implements SpeechEngine {
  /// assets 中的模型目录（pubspec.yaml 中按目录整体声明）
  static const _assetDir =
      'assets/asr/sherpa-onnx-streaming-zipformer-small-ctc-zh-int8-2025-04-01';
  static const _modelFile = 'model.int8.onnx';
  static const _tokensFile = 'tokens.txt';

  static bool _bindingsInited = false;

  sherpa_onnx.OnlineRecognizer? _recognizer;
  sherpa_onnx.OnlineStream? _stream;
  AudioRecorder? _recorder;
  StreamSubscription<Uint8List>? _audioSub;

  bool _available = false;
  bool _listening = false;

  @override
  String? lastFailureReason;

  @override
  bool get isListening => _listening;

  @override
  Future<bool> ensureAvailable() async {
    if (_available) return true;
    lastFailureReason = null;
    try {
      // 1) 麦克风权限（record 插件自带运行时权限检查）
      _recorder ??= AudioRecorder();
      final hasPerm = await _recorder!.hasPermission();
      debugPrint('[ASR-onnx] 麦克风权限: $hasPerm');
      if (!hasPerm) {
        lastFailureReason = '麦克风权限未授予';
        return false;
      }

      // 2) 模型文件：从 assets 复制到应用私有目录（onnx 需要真实文件路径）
      final dir = await _ensureModelFiles();
      if (dir == null) return false;

      // 3) 初始化识别器（首次加载约需数百毫秒，之后复用）
      if (!_bindingsInited) {
        sherpa_onnx.initBindings();
        _bindingsInited = true;
      }
      _recognizer ??= sherpa_onnx.OnlineRecognizer(
        sherpa_onnx.OnlineRecognizerConfig(
          model: sherpa_onnx.OnlineModelConfig(
            zipformer2Ctc: sherpa_onnx.OnlineZipformer2CtcModelConfig(
              model: '$dir/$_modelFile',
            ),
            tokens: '$dir/$_tokensFile',
            numThreads: 2,
            provider: 'cpu',
            modelType: 'zipformer2_ctc',
          ),
        ),
      );
      _available = true;
      debugPrint('[ASR-onnx] 初始化完成');
    } catch (e) {
      _available = false;
      lastFailureReason = '端侧识别初始化异常: $e';
      debugPrint('[ASR-onnx] 初始化异常: $e');
    }
    return _available;
  }

  /// 把 assets 里的模型文件复制到应用支持目录，返回目标目录；失败返回 null
  Future<String?> _ensureModelFiles() async {
    try {
      final supportDir = await getApplicationSupportDirectory();
      final targetDir = Directory('${supportDir.path}/sherpa-onnx-model');
      if (!targetDir.existsSync()) targetDir.createSync(recursive: true);

      for (final name in const [_modelFile, _tokensFile]) {
        final target = File('${targetDir.path}/$name');
        // 已复制过且非空则跳过（模型不会变，无需校验版本）
        if (target.existsSync() && target.lengthSync() > 0) continue;
        debugPrint('[ASR-onnx] 复制模型文件 $name ...');
        final data = await rootBundle.load('$_assetDir/$name');
        await target.writeAsBytes(data.buffer.asUint8List(), flush: true);
      }
      return targetDir.path;
    } catch (e) {
      lastFailureReason = '模型文件准备失败: $e（可能安装包未包含模型资源）';
      debugPrint('[ASR-onnx] 模型文件准备失败: $e');
      return null;
    }
  }

  @override
  Future<void> start({
    required void Function(String text, bool isFinal) onResult,
  }) async {
    final recognizer = _recognizer;
    if (recognizer == null) {
      throw StateError('识别器未初始化，请先调用 ensureAvailable()');
    }

    _stream = recognizer.createStream();
    _listening = true;
    debugPrint('[ASR-onnx] 开始录音识别');

    // recorder 在 stop/cancel 后被销毁，需重建
    _recorder ??= AudioRecorder();

    // 16kHz 单声道 16bit PCM，与模型特征提取配置一致
    final audioStream = await _recorder!.startStream(
      const RecordConfig(
        encoder: AudioEncoder.pcm16bits,
        sampleRate: 16000,
        numChannels: 1,
      ),
    );

    _audioSub = audioStream.listen(
      (bytes) {
        final stream = _stream;
        if (!_listening || stream == null) return;
        stream.acceptWaveform(
          samples: _pcm16ToFloat32(bytes),
          sampleRate: 16000,
        );
        while (recognizer.isReady(stream)) {
          recognizer.decode(stream);
        }
        final text = recognizer.getResult(stream).text;
        if (text.isNotEmpty) {
          onResult(text, false);
        }
        // 端点检测：判定一句话结束，输出最终结果后重置流继续识别下一句。
        // 仅在最终文本非空时才回调，避免静音/噪声触发的空端点把已识别文本清空。
        if (recognizer.isEndpoint(stream)) {
          final finalText = recognizer.getResult(stream).text;
          debugPrint('[ASR-onnx] 端点命中: $finalText');
          if (finalText.isNotEmpty) {
            onResult(finalText, true);
          }
          recognizer.reset(stream);
        }
      },
      onError: (Object e) {
        debugPrint('[ASR-onnx] 音频流错误: $e');
      },
    );
  }

  @override
  Future<void> stop() async {
    debugPrint('[ASR-onnx] 主动停止 stop()');
    await _teardown(flush: true);
  }

  @override
  Future<void> cancel() async {
    debugPrint('[ASR-onnx] 取消 cancel()');
    await _teardown(flush: false);
  }

  /// 结束录音并清理；[flush] 为 true 时先把缓冲音频解码完
  Future<void> _teardown({required bool flush}) async {
    _listening = false;
    await _audioSub?.cancel();
    _audioSub = null;

    final recognizer = _recognizer;
    final stream = _stream;
    if (flush && recognizer != null && stream != null) {
      try {
        stream.inputFinished();
        while (recognizer.isReady(stream)) {
          recognizer.decode(stream);
        }
        final text = recognizer.getResult(stream).text;
        debugPrint('[ASR-onnx] 停止时剩余识别结果: $text');
      } catch (e) {
        debugPrint('[ASR-onnx] flush 异常: $e');
      }
    }
    _stream = null;

    try {
      await _recorder?.stop();
    } catch (_) {}
    await _recorder?.dispose();
    _recorder = null;
  }

  /// PCM 16bit 小端字节流 → 归一化 Float32 采样
  static Float32List _pcm16ToFloat32(Uint8List bytes) {
    final n = bytes.length >> 1;
    final samples = Float32List(n);
    final data = ByteData.sublistView(bytes);
    for (var i = 0; i < n; i++) {
      samples[i] = data.getInt16(i * 2, Endian.little) / 32768.0;
    }
    return samples;
  }
}
