import 'package:dio/dio.dart';
import 'package:dio/io.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

/// 系统代理解析器：把 Android 系统配置的 HTTP 代理（如 Clash/V2Ray 的 HTTP 模式）
/// 透传给 Dio，否则 `dart:io` HttpClient 默认直连，会绕过系统代理导致 GitHub 等请求失败。
///
/// 设计要点：
/// - 启动时异步解析一次并缓存；解析失败/无代理时静默回退直连，不抛异常。
/// - 提供 [findProxy] 闭包供 Dio 的 `HttpClient.findProxy` 使用，每次请求实时读缓存值，
///   因此代理在首启后才就绪也能生效。
class SystemProxy {
  SystemProxy._();

  static const _channel = MethodChannel('com.zbaiquan.memoremind/proxy');

  /// 缓存的代理地址，形如 `127.0.0.1:7890`；null 表示直连。
  static String? _proxy;

  /// 是否已完成解析（无论成功失败）
  static bool _resolved = false;

  /// 是否已开始解析（避免重复发起方法通道调用）
  static bool _resolving = false;

  /// 启动时调用：异步读取系统代理并缓存。失败静默回退直连。
  static Future<void> resolve() async {
    if (_resolved || _resolving) return;
    _resolving = true;
    try {
      final result = await _channel.invokeMethod<String>('getSystemProxy');
      _proxy = (result == null || result.isEmpty) ? null : result;
      if (_proxy != null) {
        debugPrint('[Proxy] 检测到系统代理: $_proxy');
      } else {
        debugPrint('[Proxy] 未检测到系统代理，使用直连');
      }
    } catch (e) {
      _proxy = null;
      debugPrint('[Proxy] 读取系统代理失败，回退直连: $e');
    } finally {
      _resolved = true;
      _resolving = false;
    }
  }

  /// 供 `HttpClient.findProxy` 使用的闭包。
  static String findProxy(Uri uri) {
    final proxy = _proxy;
    if (proxy != null) return 'PROXY $proxy';
    return 'DIRECT';
  }

  /// 把系统代理应用到指定 Dio 实例（配置其底层 HttpClient 的 findProxy）。
  /// 仅在非 Web 平台生效；Web 平台由浏览器处理代理。
  static void applyTo(Dio dio) {
    if (kIsWeb) return;
    final adapter = dio.httpClientAdapter;
    if (adapter is IOHttpClientAdapter) {
      final original = adapter.onHttpClientCreate;
      adapter.onHttpClientCreate = (client) {
        client.findProxy = findProxy;
        return original?.call(client) ?? client;
      };
    }
  }
}
