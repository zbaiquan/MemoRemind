import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/providers.dart';
import '../../core/utils/datetime_ext.dart';

class AboutPage extends ConsumerWidget {
  const AboutPage({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final theme = Theme.of(context);
    final baseUrl = ref.watch(baseUrlProvider);
    final version = ref.watch(appVersionProvider).valueOrNull ?? AppInfo.version;

    return Scaffold(
      appBar: AppBar(title: const Text('关于')),
      body: ListView(
        padding: const EdgeInsets.only(bottom: 32),
        children: [
          const SizedBox(height: 24),
          Icon(
            Icons.notifications_active_rounded,
            size: 72,
            color: theme.colorScheme.primary,
          ),
          const SizedBox(height: 12),
          Center(
            child: Text(
              AppInfo.name,
              style: theme.textTheme.headlineSmall
                  ?.copyWith(fontWeight: FontWeight.bold),
            ),
          ),
          const SizedBox(height: 4),
          Center(
            child: Text(
              '版本 $version',
              style: theme.textTheme.bodyMedium
                  ?.copyWith(color: theme.colorScheme.onSurfaceVariant),
            ),
          ),
          const SizedBox(height: 24),
          Card(
            child: Column(
              children: [
                const ListTile(
                  leading: Icon(Icons.description_outlined),
                  title: Text('产品定位'),
                  subtitle: Text('自然语言录入 AI 提醒 + 结构化时间线记事'),
                ),
                ListTile(
                  leading: const Icon(Icons.dns_outlined),
                  title: const Text('当前服务器'),
                  subtitle: Text(baseUrl),
                ),
                ListTile(
                  leading: const Icon(Icons.today_rounded),
                  title: const Text('构建日期'),
                  subtitle: Text(todayString()),
                ),
              ],
            ),
          ),
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Icon(Icons.shield_outlined,
                          size: 20, color: theme.colorScheme.primary),
                      const SizedBox(width: 8),
                      Text('安全说明',
                          style: theme.textTheme.titleMedium
                              ?.copyWith(fontWeight: FontWeight.w600)),
                    ],
                  ),
                  const SizedBox(height: 12),
                  const Text(
                    '· 登录会话令牌仅保存在系统安全存储（Android Keystore 加密）\n'
                    '· 不在本地保存密码明文，不在日志中输出敏感信息\n'
                    '· 建议为后端启用 HTTPS 后，将服务器地址切换为 https://\n'
                    '· 提醒内容由你的后端推送到自建 WebHook，不经过第三方中转',
                    style: TextStyle(height: 1.7),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  static String todayString() {
    final now = DateTime.now();
    return '${now.year}-${two(now.month)}-${two(now.day)}';
  }
}
