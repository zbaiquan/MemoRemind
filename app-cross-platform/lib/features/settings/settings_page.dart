import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/providers.dart';
import '../asr/speech_engine.dart';
import '../auth/auth_controller.dart';
import '../update/update_controller.dart';
import '../update/update_dialog.dart';

class SettingsPage extends ConsumerWidget {
  const SettingsPage({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final auth = ref.watch(authProvider);
    final user = auth.valueOrNull?.user;
    final theme = Theme.of(context);

    return Scaffold(
      appBar: AppBar(title: const Text('我的')),
      body: ListView(
        padding: const EdgeInsets.only(bottom: 32),
        children: [
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Row(
                children: [
                  CircleAvatar(
                    radius: 28,
                    backgroundColor: theme.colorScheme.primaryContainer,
                    child: Icon(
                      Icons.person_rounded,
                      color: theme.colorScheme.onPrimaryContainer,
                    ),
                  ),
                  const SizedBox(width: 16),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          user?.username ?? '未登录',
                          style: theme.textTheme.titleLarge
                              ?.copyWith(fontWeight: FontWeight.w600),
                        ),
                        if (user?.email?.isNotEmpty == true)
                          Padding(
                            padding: const EdgeInsets.only(top: 2),
                            child: Text(
                              user!.email!,
                              style: theme.textTheme.bodyMedium?.copyWith(
                                color: theme.colorScheme.onSurfaceVariant,
                              ),
                            ),
                          ),
                        const SizedBox(height: 8),
                        Wrap(
                          spacing: 8,
                          children: [
                            _Badge(
                              text: user?.isVerified == true ? '邮箱已验证' : '邮箱未验证',
                              positive: user?.isVerified == true,
                            ),
                            if (user?.isAdmin == true)
                              const _Badge(text: '管理员', positive: true),
                          ],
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
          _Section(
            title: '业务配置',
            children: [
              _Tile(
                icon: Icons.webhook_rounded,
                title: '个人配置',
                subtitle: 'WebHook 推送地址、个人大模型 API',
                onTap: () => context.push('/settings/personal-config'),
              ),
            ],
          ),
          _Section(
            title: '应用设置',
            children: [
              _Tile(
                icon: Icons.dns_outlined,
                title: '服务器地址',
                subtitle: ref.watch(baseUrlProvider),
                onTap: () => _editBaseUrl(context, ref),
              ),
              _Tile(
                icon: Icons.dark_mode_outlined,
                title: '主题',
                subtitle: _themeLabel(ref.watch(themeModeProvider)),
                onTap: () => _pickTheme(context, ref),
              ),
              _Tile(
                icon: Icons.record_voice_over_outlined,
                title: '语音识别引擎',
                subtitle: _engineLabel(ref.watch(speechEngineTypeProvider)),
                onTap: () => _pickSpeechEngine(context, ref),
              ),
              _Tile(
                icon: Icons.system_update_alt_rounded,
                title: '检查更新',
                subtitle: '检测 GitHub Release 新版本',
                onTap: () => _checkUpdate(context, ref),
              ),
              _Tile(
                icon: Icons.info_outline_rounded,
                title: '关于',
                subtitle:
                    '版本 ${ref.watch(appVersionProvider).valueOrNull ?? AppInfo.version}',
                onTap: () => context.push('/settings/about'),
              ),
            ],
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 0),
            child: OutlinedButton.icon(
              onPressed: () => _logout(context, ref),
              icon: const Icon(Icons.logout_rounded),
              label: const Text('退出登录'),
              style: OutlinedButton.styleFrom(
                foregroundColor: theme.colorScheme.error,
              ),
            ),
          ),
        ],
      ),
    );
  }

  static String _themeLabel(ThemeMode mode) {
    switch (mode) {
      case ThemeMode.light:
        return '浅色';
      case ThemeMode.dark:
        return '深色';
      default:
        return '跟随系统';
    }
  }

  static String _engineLabel(SpeechEngineType type) {
    switch (type) {
      case SpeechEngineType.native:
        return '端侧离线·原生（推荐，模型按需下载）';
      case SpeechEngineType.onnx:
        return '端侧离线·Flutter（模型内置，包体较大）';
      case SpeechEngineType.system:
        return '系统语音识别（依赖系统服务）';
    }
  }

  Future<void> _pickSpeechEngine(BuildContext context, WidgetRef ref) async {
    final current = ref.read(speechEngineTypeProvider);
    final picked = await showDialog<SpeechEngineType>(
      context: context,
      builder: (ctx) => SimpleDialog(
        title: const Text('语音识别引擎'),
        children: [
          for (final type in SpeechEngineType.values)
            SimpleDialogOption(
              onPressed: () => Navigator.of(ctx).pop(type),
              child: Row(
                children: [
                  Icon(
                    type == current
                        ? Icons.radio_button_checked_rounded
                        : Icons.radio_button_unchecked_rounded,
                    size: 20,
                  ),
                  const SizedBox(width: 12),
                  Expanded(child: Text(_engineLabel(type))),
                ],
              ),
            ),
        ],
      ),
    );
    if (picked != null) {
      await ref.read(speechEngineTypeProvider.notifier).update(picked);
    }
  }

  Future<void> _editBaseUrl(BuildContext context, WidgetRef ref) async {
    final controller =
        TextEditingController(text: ref.read(baseUrlProvider));
    final result = await showDialog<String>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('服务器地址'),
        content: TextField(
          controller: controller,
          keyboardType: TextInputType.url,
          decoration: const InputDecoration(
            hintText: 'http://<服务器IP>:8066',
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(ctx).pop(controller.text.trim()),
            child: const Text('保存'),
          ),
        ],
      ),
    );

    if (result == null || result.isEmpty) return;
    await ref.read(baseUrlProvider.notifier).update(result);
    if (context.mounted) {
      ScaffoldMessenger.of(context)
          .showSnackBar(const SnackBar(content: Text('服务器地址已更新')));
    }
  }

  Future<void> _pickTheme(BuildContext context, WidgetRef ref) async {
    final current = ref.read(themeModeProvider);
    final picked = await showDialog<ThemeMode>(
      context: context,
      builder: (ctx) => SimpleDialog(
        title: const Text('主题'),
        children: [
          for (final mode in ThemeMode.values)
            SimpleDialogOption(
              onPressed: () => Navigator.of(ctx).pop(mode),
              child: Row(
                children: [
                  Icon(
                    mode == current
                        ? Icons.radio_button_checked_rounded
                        : Icons.radio_button_unchecked_rounded,
                    size: 20,
                  ),
                  const SizedBox(width: 12),
                  Text(_themeLabel(mode)),
                ],
              ),
            ),
        ],
      ),
    );
    if (picked != null) {
      await ref.read(themeModeProvider.notifier).update(picked);
    }
  }

  Future<void> _checkUpdate(BuildContext context, WidgetRef ref) async {
    final messenger = ScaffoldMessenger.of(context);
    final release = await ref.read(updateProvider.notifier).check();
    if (!context.mounted) return;
    if (release == null) {
      final phase = ref.read(updateProvider).phase;
      if (phase == UpdatePhase.upToDate) {
        messenger.showSnackBar(
          const SnackBar(content: Text('已是最新版本')),
        );
      } else {
        // phase == idle：GitHub 与后端策略均未返回有效版本信息
        // （网络不可达 / 代理未生效 / 接口异常），提示用户排查而非误报「最新」。
        messenger.showSnackBar(
          const SnackBar(
            content: Text(
              '更新检测失败：请检查网络或代理设置后重试',
            ),
            duration: Duration(seconds: 4),
          ),
        );
      }
      return;
    }
    await UpdateDialog.show(
      context,
      release,
      forced: ref.read(updateProvider).forced,
    );
  }

  Future<void> _logout(BuildContext context, WidgetRef ref) async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('退出登录'),
        content: const Text('确定要退出当前账号吗？'),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(ctx).pop(true),
            child: const Text('退出'),
          ),
        ],
      ),
    );
    if (ok == true) {
      await ref.read(authProvider.notifier).logout();
    }
  }
}

class _Section extends StatelessWidget {
  const _Section({required this.title, required this.children});

  final String title;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(24, 20, 24, 8),
          child: Text(
            title,
            style: Theme.of(context).textTheme.labelLarge?.copyWith(
                  color: Theme.of(context).colorScheme.primary,
                ),
          ),
        ),
        Card(
          margin: const EdgeInsets.symmetric(horizontal: 16),
          child: Column(children: children),
        ),
      ],
    );
  }
}

class _Tile extends StatelessWidget {
  const _Tile({
    required this.icon,
    required this.title,
    required this.subtitle,
    required this.onTap,
  });

  final IconData icon;
  final String title;
  final String subtitle;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return ListTile(
      leading: Icon(icon),
      title: Text(title),
      subtitle: Text(subtitle, maxLines: 1, overflow: TextOverflow.ellipsis),
      trailing: const Icon(Icons.chevron_right_rounded),
      onTap: onTap,
    );
  }
}

class _Badge extends StatelessWidget {
  const _Badge({required this.text, required this.positive});

  final String text;
  final bool positive;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
      decoration: BoxDecoration(
        color: positive
            ? scheme.tertiaryContainer
            : scheme.surfaceContainerHighest,
        borderRadius: BorderRadius.circular(8),
      ),
      child: Text(
        text,
        style: TextStyle(
          fontSize: 12,
          color: positive ? scheme.onTertiaryContainer : scheme.onSurfaceVariant,
        ),
      ),
    );
  }
}
