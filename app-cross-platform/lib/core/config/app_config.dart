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

  /// 发布仓库（GitHub Releases）
  static const String updateGithubOwner = '<OWNER>';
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
}
