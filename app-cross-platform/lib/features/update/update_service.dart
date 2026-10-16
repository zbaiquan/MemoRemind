import 'package:dio/dio.dart';
import 'package:ota_update/ota_update.dart';

import '../../core/config/app_config.dart';

/// GitHub Release 上解析出的可更新版本信息
class AppRelease {
  AppRelease({
    required this.version,
    required this.tagName,
    required this.notes,
    required this.apkUrl,
    required this.apkName,
    this.sha256,
  });

  /// 去掉 `v` 前缀的版本号，如 `1.0.6`
  final String version;

  /// 原始 tag，如 `v1.0.6`
  final String tagName;

  /// Release 发布说明（Markdown）
  final String notes;

  /// APK 资产下载地址
  final String apkUrl;

  /// APK 资产文件名（作为 OTA 下载的目标文件名，不能含 `/`）
  final String apkName;

  /// SHA256SUMS.txt 中的校验值（可能为 null）
  final String? sha256;
}

/// 语义化版本比较：a>b 返回正数，a<b 返回负数，相等返回 0。
/// 支持 `1.0.6`、`1.0.6-rc1` 等；非数字段按 0 处理（预备发布默认已被 latest 接口排除）。
int compareVersions(String a, String b) {
  List<int> nums(String v) =>
      v.split(RegExp(r'[.\-+]')).map((s) => int.tryParse(s) ?? 0).toList();
  final x = nums(a);
  final y = nums(b);
  final n = x.length > y.length ? x.length : y.length;
  for (var i = 0; i < n; i++) {
    final xi = i < x.length ? x[i] : 0;
    final yi = i < y.length ? y[i] : 0;
    if (xi != yi) return xi - yi;
  }
  return 0;
}

/// 应用内更新服务：负责「查版本」与「下载安装」两件事。
///
/// 设计原则：所有网络访问都静默降级——失败只返回 null / 错误状态，绝不抛出异常。
/// 更新检测走 GitHub，与 App 主业务（用户自建后端）完全隔离，互不影响。
class UpdateService {
  UpdateService({Dio? dio})
      : _dio = dio ??
            Dio(
              BaseOptions(
                connectTimeout: const Duration(
                  milliseconds: AppConfig.updateCheckTimeoutMs,
                ),
                receiveTimeout: const Duration(
                  milliseconds: AppConfig.updateCheckTimeoutMs,
                ),
                headers: const {
                  'Accept': 'application/vnd.github+json',
                  'X-GitHub-Api-Version': '2022-11-28',
                  // GitHub API 要求请求携带 User-Agent，缺失会返回 403
                  'User-Agent': 'MemoRemind-Updater',
                },
              ),
            );

  final Dio _dio;

  static const String _apiBase = 'https://api.github.com';

  /// 拉取最新正式版；任何异常（限流 / 断网 / 解析失败）都返回 null
  Future<AppRelease?> fetchLatest() async {
    try {
      final resp = await _dio.get<Map<String, dynamic>>(
        '$_apiBase/repos/${AppConfig.updateGithubOwner}/'
        '${AppConfig.updateGithubRepo}/releases/latest',
      );
      final data = resp.data;
      if (data == null) return null;

      final tag = (data['tag_name'] ?? '').toString();
      if (tag.isEmpty) return null;
      final version = tag.startsWith('v') ? tag.substring(1) : tag;

      final assets = (data['assets'] as List?) ?? const <dynamic>[];
      String? apkUrl;
      String? apkName;
      String? sumsUrl;
      for (final a in assets) {
        final m = (a as Map).cast<String, dynamic>();
        final name = (m['name'] ?? '').toString();
        final url = (m['browser_download_url'] ?? '').toString();
        if (name.endsWith('-release.apk') && apkUrl == null) {
          apkUrl = url;
          apkName = name;
        } else if (name == 'SHA256SUMS.txt') {
          sumsUrl = url;
        }
      }
      if (apkUrl == null || apkName == null) return null;

      final sha256 =
          sumsUrl == null ? null : await _fetchSha256(sumsUrl, apkName);

      return AppRelease(
        version: version,
        tagName: tag,
        notes: (data['body'] ?? '').toString(),
        apkUrl: apkUrl,
        apkName: apkName,
        sha256: sha256,
      );
    } catch (_) {
      // 静默降级：GitHub 检测失败不影响 App 任何业务功能
      return null;
    }
  }

  /// 从 SHA256SUMS.txt 中解析目标 APK 的校验值（格式：`<sha256>  <filename>`）
  Future<String?> _fetchSha256(String sumsUrl, String apkName) async {
    try {
      final resp = await _dio.get<String>(
        sumsUrl,
        options: Options(responseType: ResponseType.plain),
      );
      for (final line in (resp.data ?? '').split('\n')) {
        final parts = line.trim().split(RegExp(r'\s+'));
        if (parts.length >= 2 && parts.last == apkName) return parts.first;
      }
    } catch (_) {
      // 校验值获取失败不阻塞更新，仅退化为「不校验」
    }
    return null;
  }

  /// 下载并触发系统安装；事件流由调用方消费
  Stream<OtaEvent> downloadAndInstall(AppRelease release) {
    return OtaUpdate().execute(
      release.apkUrl,
      destinationFilename: release.apkName,
      sha256checksum: release.sha256,
      androidProviderAuthority:
          '${AppConfig.androidPackageName}.ota_update_provider',
    );
  }

  /// 取消当前下载
  Future<void> cancel() => OtaUpdate().cancel();
}
