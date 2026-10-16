import 'package:dio/dio.dart';
import 'package:ota_update/ota_update.dart';

import '../../core/config/app_config.dart';
import '../../core/network/api_client.dart';
import '../../core/network/proxy_resolver.dart';

/// GitHub Release 上解析出的可更新版本信息
class AppRelease {
  AppRelease({
    required this.version,
    required this.tagName,
    required this.notes,
    required this.apkUrl,
    required this.apkName,
    this.sha256,
    this.title,
  });

  /// 去掉 `v` 前缀的版本号，如 `1.0.6`
  final String version;

  /// 原始 tag，如 `v1.0.6`
  final String tagName;

  /// 弹窗标题（来自后端策略覆盖）；为空时弹窗回退用 [tagName]
  final String? title;

  /// Release 发布说明（Markdown）
  final String notes;

  /// APK 资产下载地址
  final String apkUrl;

  /// APK 资产文件名（作为 OTA 下载的目标文件名，不能含 `/`）
  final String apkName;

  /// SHA256SUMS.txt 中的校验值（可能为 null）
  final String? sha256;
}

/// 后端下发的更新策略（存 sys_config 键值表，见 sql/migration_v3_app_update.sql）。
/// 任一字段留空即表示「不覆盖 / 不启用」，客户端回退到 GitHub Release 的信息。
class UpdatePolicy {
  const UpdatePolicy({
    this.latestVersion = '',
    this.minSupportVersion = '',
    this.title = '',
    this.content = '',
    this.downloadUrl = '',
    this.forceEnabled = false,
  });

  final String latestVersion;
  final String minSupportVersion;
  final String title;
  final String content;
  final String downloadUrl;
  final bool forceEnabled;
}

/// 语义化版本比较：a>b 返回正数，a<b 返回负数，相等返回 0。
///
/// 遵循 SemVer 预发布规则：`1.0.6-rc1` **小于** `1.0.6`（预发布低于正式版）；
/// 同为预发布时逐段比较（数字段按数值、数字段低于字母段）。忽略 `v` 前缀与 `+build` 后缀。
int compareVersions(String a, String b) {
  final x = _parseSemver(a);
  final y = _parseSemver(b);
  for (var i = 0; i < 3; i++) {
    if (x.core[i] != y.core[i]) return x.core[i] - y.core[i];
  }
  final xp = x.pre;
  final yp = y.pre;
  if (xp == null && yp == null) return 0;
  if (xp == null) return 1; // 正式版 > 预发布
  if (yp == null) return -1;
  final n = xp.length > yp.length ? xp.length : yp.length;
  for (var i = 0; i < n; i++) {
    if (i >= xp.length) return -1; // 前缀较短者更小
    if (i >= yp.length) return 1;
    final c = _comparePrePart(xp[i], yp[i]);
    if (c != 0) return c;
  }
  return 0;
}

class _Semver {
  _Semver(this.core, this.pre);

  final List<int> core;
  final List<String>? pre;
}

_Semver _parseSemver(String v) {
  var s = v.trim();
  if (s.startsWith('v') || s.startsWith('V')) s = s.substring(1);
  final plus = s.indexOf('+'); // 丢弃 build metadata
  if (plus >= 0) s = s.substring(0, plus);
  final dash = s.indexOf('-');
  final coreStr = dash >= 0 ? s.substring(0, dash) : s;
  final preStr = dash >= 0 ? s.substring(dash + 1) : '';
  final parts = coreStr.split('.');
  final core = List<int>.generate(
    3,
    (i) => i < parts.length ? (int.tryParse(parts[i]) ?? 0) : 0,
  );
  return _Semver(core, preStr.isEmpty ? null : preStr.split('.'));
}

int _comparePrePart(String a, String b) {
  final na = int.tryParse(a);
  final nb = int.tryParse(b);
  if (na != null && nb != null) return na - nb;
  if (na != null) return -1; // 数字标识符 < 字母标识符
  if (nb != null) return 1;
  return a.compareTo(b);
}

/// 应用内更新服务：负责「查版本」与「下载安装」两件事。
///
/// 设计原则：所有网络访问都静默降级——失败只返回 null / 错误状态，绝不抛出异常。
/// 版本信息有两个互相独立的源，各自降级：
///   1. GitHub Release（第三方）——「可选更新」的默认来源；
///   2. 自建后端 `/api/app/version`（策略源）——「强制更新」判定与文案/下载地址覆盖。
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
            ) {
    // GitHub Release 检测必须走系统代理，否则本地代理环境下会静默失败、
    // 误判为「已是最新版本」。
    SystemProxy.applyTo(_dio);
  }

  final Dio _dio;

  static const String _apiBase = 'https://api.github.com';

  /// 拉取后端更新策略；后端不可达 / 未登录 / 超时一律返回 null（静默降级）。
  ///
  /// 免登录接口，冷启动即可调用；超时受 [AppConfig.updatePolicyTimeoutMs] 约束。
  Future<UpdatePolicy?> fetchPolicy(ApiClient api) async {
    try {
      final resp = await api.get(AppConfig.updatePolicyPath).timeout(
            const Duration(milliseconds: AppConfig.updatePolicyTimeoutMs),
          );
      final data = ApiClient.dataMap(resp);
      return UpdatePolicy(
        latestVersion: (data['latest_version'] ?? '').toString(),
        minSupportVersion: (data['min_support_version'] ?? '').toString(),
        title: (data['title'] ?? '').toString(),
        content: (data['content'] ?? '').toString(),
        downloadUrl: (data['download_url'] ?? '').toString(),
        forceEnabled: data['force_enabled'] == true,
      );
    } catch (_) {
      // 静默降级：后端不可用时只走 GitHub 的「可选更新」，绝不触发强制更新
      return null;
    }
  }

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

      // 架构感知的 APK 资产匹配：
      // - 新 CI 产物命名：app-flutter-arm64.apk / app-native-android-arm64.apk
      // - 旧 CI 产物命名：memoremind-<tag>-release.apk（向后兼容）
      // 当前为 Flutter 版，优先匹配 app-flutter-*.apk；原生版应匹配 app-native-*.apk。
      const flutterPrefix = 'app-flutter-';
      const legacySuffix = '-release.apk';
      for (final a in assets) {
        final m = (a as Map).cast<String, dynamic>();
        final name = (m['name'] ?? '').toString();
        final url = (m['browser_download_url'] ?? '').toString();
        if (apkUrl == null && name.startsWith(flutterPrefix) && name.endsWith('.apk')) {
          apkUrl = url;
          apkName = name;
        } else if (apkUrl == null && name.endsWith(legacySuffix)) {
          apkUrl = url;
          apkName = name;
        } else if (name == 'SHA256SUMS-flutter.txt' || name == 'SHA256SUMS.txt') {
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
