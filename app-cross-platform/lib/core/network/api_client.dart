import 'package:dio/dio.dart';

import '../config/app_config.dart';
import '../storage/app_prefs.dart';
import '../storage/secure_store.dart';
import 'api_exception.dart';
import 'proxy_resolver.dart';

/// 统一 HTTP 客户端：
/// - 请求时动态注入当前服务器地址（支持运行时切换）
/// - 自动携带会话令牌（Cookie: session_token=...），与后端 Cookie 会话机制对齐
/// - 统一把 Dio 异常转换为 [ApiException]
class ApiClient {
  ApiClient(this._prefs, this._secureStore) {
    dio = Dio(
      BaseOptions(
        connectTimeout: const Duration(milliseconds: AppConfig.connectTimeoutMs),
        receiveTimeout: const Duration(milliseconds: AppConfig.receiveTimeoutMs),
        sendTimeout: const Duration(milliseconds: AppConfig.connectTimeoutMs),
        // 固定声明接受 JSON，后端据此返回 JSON 而非页面重定向
        headers: const {'Accept': 'application/json'},
      ),
    );

    // 让后端请求也走系统代理（用户可能通过代理访问自建后端）
    SystemProxy.applyTo(dio);

    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) async {
          options.baseUrl = _prefs.baseUrl;
          final token = await _secureStore.readToken();
          if (token != null && token.isNotEmpty) {
            options.headers['Cookie'] = 'session_token=$token';
          }
          handler.next(options);
        },
      ),
    );
  }

  late final Dio dio;
  final AppPrefs _prefs;
  final SecureStore _secureStore;

  Future<Response<dynamic>> get(String path, {Map<String, dynamic>? query}) =>
      _run(() => dio.get(path, queryParameters: query));

  Future<Response<dynamic>> postForm(
    String path,
    Map<String, dynamic> form,
  ) =>
      _run(() => dio.post(path, data: FormData.fromMap(form)));

  Future<Response<dynamic>> postJson(
    String path,
    Map<String, dynamic> body,
  ) =>
      _run(() => dio.post(path, data: body));

  Future<Response<dynamic>> putForm(
    String path,
    Map<String, dynamic> form,
  ) =>
      _run(() => dio.put(path, data: FormData.fromMap(form)));

  Future<Response<dynamic>> delete(String path) =>
      _run(() => dio.delete(path));

  Future<Response<dynamic>> _run(
    Future<Response<dynamic>> Function() call,
  ) async {
    try {
      return await call();
    } on DioException catch (e) {
      throw ApiException.fromDio(e);
    } catch (e) {
      throw ApiException(message: '未知错误：$e');
    }
  }

  /// 原始响应体
  static Map<String, dynamic> bodyMap(Response<dynamic> r) => _bodyMap(r);

  /// 解析 {success, data} 中的 data 对象
  static Map<String, dynamic> dataMap(Response<dynamic> r) {
    final body = _bodyMap(r);
    final data = body['data'];
    if (data is Map) return data.cast<String, dynamic>();
    return <String, dynamic>{};
  }

  /// 后端统一返回 {success: bool}；success=false 时抛出异常
  static void ensureSuccess(Response<dynamic> r) {
    final body = _bodyMap(r);
    if (body['success'] == false) {
      throw ApiException(
        message: (body['error'] ?? '操作失败').toString(),
        statusCode: r.statusCode,
      );
    }
  }

  static Map<String, dynamic> _bodyMap(Response<dynamic> r) {
    final data = r.data;
    if (data is Map) return data.cast<String, dynamic>();
    return <String, dynamic>{};
  }
}
