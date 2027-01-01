/// 全局常量与构建期配置
class AppConfig {
  AppConfig._();

  /// 应用名（展示用）
  static const String appName = 'MemoRemind';

  /// 默认后端地址：自建服务，首次启动预填占位符，用户需在登录页/设置页修改为实际地址
  static const String defaultBaseUrl = 'http://<服务器IP>:8066';

  /// 连接超时（毫秒）
  static const int connectTimeoutMs = 15000;

  /// 读取超时（毫秒）：AI 语义解析可能耗时较长，需放宽
  static const int receiveTimeoutMs = 120000;

  /// 列表分页大小
  static const int reminderPageSize = 20;
  static const int timelinePageSize = 50;

  // ---- 应用内更新（GitHub Release，公开信息，非敏感）----

  /// 发布仓库（GitHub Releases）。
  /// 构建期通过 `--dart-define=GITHUB_OWNER=<owner>` 注入，默认占位符，
  /// 避免把个人账号名写进公开仓库；CI 可直接用 `${{ github.repository_owner }}`。
  static const String updateGithubOwner = String.fromEnvironment(
    'GITHUB_OWNER',
    defaultValue: '<OWNER>',
  );
  static const String updateGithubRepo = 'MemoRemind';

  /// Android 应用包名，用于拼接 ota_update 的 FileProvider authority
  static const String androidPackageName = 'com.zbaiquan.memoremind';

  /// 检查更新的请求超时（毫秒）——超时即静默跳过，不阻塞主业务。
  /// 走代理时首连较慢，放宽到 15s。
  static const int updateCheckTimeoutMs = 15000;

  /// 后端「更新策略」接口路径（免登录只读，数据存 sys_config 键值表）
  static const String updatePolicyPath = '/api/app/version';

  /// 策略接口超时（毫秒）——仅用于强制更新策略探测，超时即静默放弃该源
  static const int updatePolicyTimeoutMs = 4000;

  /// 启动时自动检查更新的最小间隔（避免每次冷启动都请求 GitHub）
  static const Duration autoUpdateCheckInterval = Duration(hours: 24);

  // ---- 端侧语音识别模型（路线1：模型不内置 APK，首次启动后台下载）----

  /// 主下载源：独立公开仓库 MemoRemind-Assets 的 raw 文件（可匿名 GET）。
  /// 构建时可用 `--dart-define=ASR_MODEL_BASE_URL=<可匿名访问的地址>/` 覆盖；
  /// 未显式覆盖时按注入的 `GITHUB_OWNER` 自动派生，owner 未注入则保持占位符。
  /// 目标目录下需存在 model.int8.onnx / tokens.txt / bbpe.model 三个文件。
  static const String _asrModelBaseUrlOverride = String.fromEnvironment(
    'ASR_MODEL_BASE_URL',
    defaultValue: '',
  );
  static const String _asrModelFallbackBaseUrlOverride = String.fromEnvironment(
    'ASR_MODEL_FALLBACK_BASE_URL',
    defaultValue: '',
  );

  static String get asrModelBaseUrl {
    if (_asrModelBaseUrlOverride.isNotEmpty) return _asrModelBaseUrlOverride;
    return 'https://raw.githubusercontent.com/$updateGithubOwner/MemoRemind-Assets/main/asr/';
  }

  /// 备用下载源：同一公开仓库的 Release 资产；主源失败时自动回退。
  static String get asrModelFallbackBaseUrl {
    if (_asrModelFallbackBaseUrlOverride.isNotEmpty) {
      return _asrModelFallbackBaseUrlOverride;
    }
    return 'https://github.com/$updateGithubOwner/MemoRemind-Assets/releases/download/asr-model-v1/';
  }

  /// 按序尝试的下载源（去重）。
  static List<String> get asrModelBaseUrls =>
      asrModelBaseUrl == asrModelFallbackBaseUrl
          ? [asrModelBaseUrl]
          : [asrModelBaseUrl, asrModelFallbackBaseUrl];

  /// 模型文件名清单（流式 zipformer2 CTC 中文 int8 模型）
  static const List<String> asrModelFiles = [
    'model.int8.onnx',
    'tokens.txt',
    'bbpe.model',
  ];

  /// 模型文件预期大小（字节），用于下载完整性校验；为 0 表示跳过大小校验。
  /// 实测自 sherpa-onnx-streaming-zipformer-small-ctc-zh-int8-2025-04-01
  /// （见 docs/android-apk-size-optimization.md），允许 ±2% 偏差。
  static const Map<String, int> asrModelExpectedSizes = {
    'model.int8.onnx': 26342340,
    'tokens.txt': 13366,
    'bbpe.model': 255180,
  };
}
