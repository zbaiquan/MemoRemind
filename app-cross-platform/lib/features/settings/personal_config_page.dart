import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/api_exception.dart';
import '../../core/providers.dart';
import '../../data/models/user_config.dart';
import '../../widgets/state_views.dart';
import '../auth/auth_controller.dart';

final userConfigProvider = FutureProvider<UserConfig>((ref) async {
  return ref.read(configRepositoryProvider).getMyConfig();
});

class PersonalConfigPage extends ConsumerStatefulWidget {
  const PersonalConfigPage({super.key});

  @override
  ConsumerState<PersonalConfigPage> createState() =>
      _PersonalConfigPageState();
}

class _PersonalConfigPageState extends ConsumerState<PersonalConfigPage> {
  final _formKey = GlobalKey<FormState>();
  final _webhookUrl = TextEditingController();
  final _webhookSecret = TextEditingController();
  final _webhookKeywords = TextEditingController();
  final _llmApiUrl = TextEditingController();
  final _llmApiKey = TextEditingController();
  final _llmModel = TextEditingController();

  String _webhookType = 'dingtalk';
  bool _initialized = false;
  bool _saving = false;
  bool _testing = false;
  bool _hasWebhookSecret = false;
  bool _hasLlmKey = false;

  @override
  void dispose() {
    _webhookUrl.dispose();
    _webhookSecret.dispose();
    _webhookKeywords.dispose();
    _llmApiUrl.dispose();
    _llmApiKey.dispose();
    _llmModel.dispose();
    super.dispose();
  }

  void _hydrate(UserConfig config) {
    if (_initialized) return;
    _initialized = true;
    _webhookUrl.text = config.webhookUrl;
    _webhookKeywords.text = config.webhookKeywords;
    _llmApiUrl.text = config.llmApiUrl;
    _llmModel.text = config.llmModel;
    _webhookType = config.webhookType.isEmpty ? 'dingtalk' : config.webhookType;
    // 密钥接口不回显，仅记录是否已存在
    _hasWebhookSecret = config.hasWebhook && config.webhookSecret.isEmpty;
    _hasLlmKey = config.hasLlm;
  }

  Future<void> _save() async {
    FocusScope.of(context).unfocus();
    if (!_formKey.currentState!.validate()) return;

    setState(() => _saving = true);
    try {
      await ref.read(configRepositoryProvider).saveMyConfig(
            webhookUrl: _webhookUrl.text.trim(),
            webhookType: _webhookType,
            webhookSecret: _webhookSecret.text.trim(),
            webhookKeywords: _webhookKeywords.text.trim(),
            llmApiUrl: _llmApiUrl.text.trim(),
            llmApiKey: _llmApiKey.text.trim(),
            llmModel: _llmModel.text.trim(),
          );
      // 已保存的密钥不回显，随后清空输入框
      _webhookSecret.clear();
      _llmApiKey.clear();
      ref.invalidate(userConfigProvider);
      if (mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(const SnackBar(content: Text('配置已保存')));
      }
    } on ApiException catch (e) {
      if (e.isUnauthorized) {
        await ref.read(authProvider.notifier).handleUnauthorized();
        return;
      }
      if (mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text(e.message)));
      }
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Future<void> _testWebhook() async {
    setState(() => _testing = true);
    try {
      final message = await ref.read(configRepositoryProvider).testWebhook();
      if (mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text(message)));
      }
    } on ApiException catch (e) {
      if (e.isUnauthorized) {
        await ref.read(authProvider.notifier).handleUnauthorized();
        return;
      }
      if (mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text(e.message)));
      }
    } finally {
      if (mounted) setState(() => _testing = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final asyncConfig = ref.watch(userConfigProvider);

    return Scaffold(
      appBar: AppBar(title: const Text('个人配置')),
      body: asyncConfig.when(
        loading: () => const LoadingView(),
        error: (e, _) => ErrorView(
          message: e is ApiException ? e.message : '加载失败：$e',
          onRetry: () => ref.invalidate(userConfigProvider),
        ),
        data: (config) {
          _hydrate(config);
          return Form(
            key: _formKey,
            child: ListView(
              padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
              children: [
                _SectionHeader(
                  icon: Icons.webhook_rounded,
                  title: '消息推送（WebHook）',
                  subtitle: '提醒到期后推送到你的飞书 / 钉钉机器人',
                ),
                const SizedBox(height: 12),
                TextFormField(
                  controller: _webhookUrl,
                  keyboardType: TextInputType.url,
                  decoration: const InputDecoration(
                    labelText: 'WebHook 地址',
                    hintText: 'https://oapi.dingtalk.com/robot/send?access_token=...',
                  ),
                  validator: (v) {
                    final s = v?.trim() ?? '';
                    if (s.isEmpty) return null;
                    if (!s.startsWith('http://') && !s.startsWith('https://')) {
                      return '地址需以 http(s):// 开头';
                    }
                    return null;
                  },
                ),
                const SizedBox(height: 16),
                DropdownButtonFormField<String>(
                  initialValue: _webhookType,
                  decoration: const InputDecoration(labelText: 'WebHook 类型'),
                  items: [
                    for (final entry in UserConfig.webhookTypes.entries)
                      DropdownMenuItem(
                        value: entry.key,
                        child: Text(entry.value),
                      ),
                  ],
                  onChanged: (v) =>
                      setState(() => _webhookType = v ?? 'dingtalk'),
                ),
                const SizedBox(height: 16),
                TextFormField(
                  controller: _webhookSecret,
                  decoration: InputDecoration(
                    labelText: '签名密钥（选填）',
                    helperText: _hasWebhookSecret ? '已保存密钥，留空则不修改' : null,
                    suffixIcon: const Icon(Icons.key_outlined),
                  ),
                ),
                const SizedBox(height: 16),
                TextFormField(
                  controller: _webhookKeywords,
                  decoration: const InputDecoration(
                    labelText: '自定义关键词（选填，逗号分隔）',
                    suffixIcon: Icon(Icons.tag_rounded),
                  ),
                ),
                const SizedBox(height: 12),
                OutlinedButton.icon(
                  onPressed: _testing ? null : _testWebhook,
                  icon: _testing
                      ? const SizedBox(
                          height: 16,
                          width: 16,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Icon(Icons.send_rounded),
                  label: const Text('发送测试消息'),
                ),
                const SizedBox(height: 28),
                _SectionHeader(
                  icon: Icons.smart_toy_outlined,
                  title: '个人大模型（选填）',
                  subtitle: '留空则使用平台默认模型进行语义解析',
                ),
                const SizedBox(height: 12),
                TextFormField(
                  controller: _llmApiUrl,
                  keyboardType: TextInputType.url,
                  decoration: const InputDecoration(
                    labelText: 'API 地址（OpenAI 兼容）',
                    hintText: 'https://ark.cn-beijing.volces.com/api/v3/chat/completions',
                  ),
                ),
                const SizedBox(height: 16),
                TextFormField(
                  controller: _llmApiKey,
                  obscureText: true,
                  decoration: InputDecoration(
                    labelText: 'API Key',
                    helperText: _hasLlmKey ? '已保存 Key，留空则不修改' : null,
                    suffixIcon: const Icon(Icons.vpn_key_outlined),
                  ),
                ),
                const SizedBox(height: 16),
                TextFormField(
                  controller: _llmModel,
                  decoration: const InputDecoration(
                    labelText: '模型名称（选填）',
                    hintText: '如 doubao-seed-2-1-lite-260915',
                    suffixIcon: Icon(Icons.memory_rounded),
                  ),
                ),
                const SizedBox(height: 32),
                FilledButton.icon(
                  onPressed: _saving ? null : _save,
                  icon: _saving
                      ? const SizedBox(
                          height: 18,
                          width: 18,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Icon(Icons.save_rounded),
                  label: const Text('保存配置'),
                ),
              ],
            ),
          );
        },
      ),
    );
  }
}

class _SectionHeader extends StatelessWidget {
  const _SectionHeader({
    required this.icon,
    required this.title,
    required this.subtitle,
  });

  final IconData icon;
  final String title;
  final String subtitle;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Row(
      children: [
        Icon(icon, size: 20, color: theme.colorScheme.primary),
        const SizedBox(width: 8),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                title,
                style: theme.textTheme.titleMedium
                    ?.copyWith(fontWeight: FontWeight.w600),
              ),
              Text(
                subtitle,
                style: theme.textTheme.bodySmall
                    ?.copyWith(color: theme.colorScheme.onSurfaceVariant),
              ),
            ],
          ),
        ),
      ],
    );
  }
}
