import 'dart:io';

import 'package:dio/dio.dart';

/// 统一的业务异常，屏蔽底层网络库细节，便于上层统一展示
class ApiException implements Exception {
  ApiException({
    required this.message,
    this.statusCode,
    this.isNetworkError = false,
    this.isUnauthorized = false,
  });

  final String message;
  final int? statusCode;

  /// 网络不可达 / 超时等连接层错误
  final bool isNetworkError;

  /// 会话失效（HTTP 401）
  final bool isUnauthorized;

  @override
  String toString() => message;

  /// 将 Dio 异常映射为可读的业务异常
  static ApiException fromDio(DioException e) {
    final res = e.response;
    if (res != null) {
      final code = res.statusCode;
      final data = res.data;
      String msg = '请求失败（HTTP $code）';
      if (data is Map) {
        final dynamic raw = data['error'] ?? data['detail'] ?? data['message'];
        if (raw != null && raw.toString().trim().isNotEmpty) {
          msg = raw.toString();
        }
      }
      return ApiException(
        message: msg,
        statusCode: code,
        isUnauthorized: code == 401,
      );
    }

    // 无响应：多为连接/超时/域名问题
    switch (e.type) {
      case DioExceptionType.connectionTimeout:
      case DioExceptionType.sendTimeout:
        return ApiException(message: '连接服务器超时，请检查服务器地址与网络', isNetworkError: true);
      case DioExceptionType.receiveTimeout:
        return ApiException(message: '服务器响应超时，请稍后重试', isNetworkError: true);
      case DioExceptionType.connectionError:
        // 连接层失败时给出可排查信息：OS 错误号 + 实际请求地址
        // （用户没有 adb，只能靠界面文字定位）
        return ApiException(
          message: _describeConnectionFailure(e),
          isNetworkError: true,
        );
      case DioExceptionType.cancel:
        return ApiException(message: '请求已取消');
      default:
        return ApiException(message: '网络异常：${e.message ?? '未知错误'}', isNetworkError: true);
    }
  }

  /// 组合出连接失败的可排查详情。
  /// Dio 只暴露 SocketException 的 message（固定为 “Connection failed”），
  /// 真正的 errno 在 `osError` 里，必须显式取出，否则无从判断是被系统拦截、
  /// 无路由还是端口不通。
  static String _describeConnectionFailure(DioException e) {
    final buffer = StringBuffer('无法连接服务器，请检查网络与服务器地址');
    final error = e.error;
    if (error is SocketException) {
      final os = error.osError;
      if (os != null) {
        buffer.write('\n底层错误：${error.message}（${os.message}，errno=${os.errorCode}）');
      } else {
        buffer.write('\n底层错误：${error.message}');
      }
    } else if (error != null) {
      buffer.write('\n底层错误：$error');
    } else {
      final detail = (e.message ?? '').trim();
      if (detail.isNotEmpty) buffer.write('\n底层错误：$detail');
    }
    buffer.write('\n请求地址：${e.requestOptions.uri}');
    return buffer.toString();
  }
}
