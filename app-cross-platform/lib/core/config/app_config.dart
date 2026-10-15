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
}
