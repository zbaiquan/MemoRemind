import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/network/api_exception.dart';
import '../../core/providers.dart';
import 'auth_controller.dart';

class LoginPage extends ConsumerStatefulWidget {
  const LoginPage({super.key});

  @override
  ConsumerState<LoginPage> createState() => _LoginPageState();
}

class _LoginPageState extends ConsumerState<LoginPage> {
  final _formKey = GlobalKey<FormState>();
  final _username = TextEditingController();
  final _password = TextEditingController();
  late final TextEditingController _baseUrl =
      TextEditingController(text: ref.read(baseUrlProvider));

  bool _obscure = true;
  bool _submitting = false;
  bool _remember = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _remember = ref.read(appPrefsProvider).rememberCredentials;
    if (_remember) _restoreSavedCredentials();
  }

  /// 读取上次保存的账号密码（Keystore 加密存储）并回填
  Future<void> _restoreSavedCredentials() async {
    final store = ref.read(secureStoreProvider);
    final username = await store.readSavedUsername();
    final password = await store.readSavedPassword();
    if (!mounted || username == null || password == null) return;
    _username.text = username;
    _password.text = password;
  }

  /// 勾选状态普通存储；取消勾选立即清除加密保存的凭据
  Future<void> _setRemember(bool value) async {
    setState(() => _remember = value);
    await ref.read(appPrefsProvider).setRememberCredentials(value);
    if (!value) {
      await ref.read(secureStoreProvider).clearSavedCredentials();
    }
  }

  @override
  void dispose() {
    _username.dispose();
    _password.dispose();
    _baseUrl.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    FocusScope.of(context).unfocus();
    if (!_formKey.currentState!.validate()) return;

    // 输入框中的地址可能尚未点“保存地址”，登录前先应用，
    // 否则请求会打到上次保存的旧地址（典型的“改了地址仍连不上”）
    final typed = _baseUrl.text.trim();
    if (typed.isNotEmpty && typed != ref.read(baseUrlProvider)) {
      await ref.read(baseUrlProvider.notifier).update(typed);
    }

    setState(() {
      _submitting = true;
      _error = null;
    });
    final store = ref.read(secureStoreProvider);
    final remember = _remember;
    final username = _username.text.trim();
    final password = _password.text;
    try {
      await ref.read(authProvider.notifier).login(
            username: username,
            password: password,
          );
      // 登录成功后按勾选状态保存/清除凭据，再由路由重定向到主页
      if (remember) {
        await store.writeSavedCredentials(
          username: username,
          password: password,
        );
      } else {
        await store.clearSavedCredentials();
      }
    } on ApiException catch (e) {
      setState(() => _error = e.message);
    } catch (e) {
      setState(() => _error = '登录失败：$e');
    } finally {
      if (mounted) setState(() => _submitting = false);
    }
  }

  Future<void> _saveBaseUrl() async {
    final url = _baseUrl.text.trim();
    if (url.isEmpty) return;
    await ref.read(baseUrlProvider.notifier).update(url);
    if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('服务器地址已保存')),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final authConfig = ref.watch(authConfigProvider);
    final allowRegister =
        authConfig.valueOrNull?.allowPublicRegistration ?? true;

    return Scaffold(
      body: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 32),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 420),
              child: Form(
                key: _formKey,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Icon(
                      Icons.notifications_active_rounded,
                      size: 64,
                      color: theme.colorScheme.primary,
                    ),
                    const SizedBox(height: 16),
                    Text(
                      'MemoRemind',
                      textAlign: TextAlign.center,
                      style: theme.textTheme.headlineSmall
                          ?.copyWith(fontWeight: FontWeight.bold),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      'AI 口语提醒 · 时间线记事',
                      textAlign: TextAlign.center,
                      style: theme.textTheme.bodyMedium
                          ?.copyWith(color: theme.colorScheme.onSurfaceVariant),
                    ),
                    const SizedBox(height: 32),
                    TextFormField(
                      controller: _username,
                      textInputAction: TextInputAction.next,
                      autofillHints: const [AutofillHints.username],
                      decoration: const InputDecoration(
                        labelText: '用户名或邮箱',
                        prefixIcon: Icon(Icons.person_outline_rounded),
                      ),
                      validator: (v) =>
                          (v == null || v.trim().isEmpty) ? '请输入用户名' : null,
                    ),
                    const SizedBox(height: 16),
                    TextFormField(
                      controller: _password,
                      obscureText: _obscure,
                      autofillHints: const [AutofillHints.password],
                      onFieldSubmitted: (_) => _submit(),
                      decoration: InputDecoration(
                        labelText: '密码',
                        prefixIcon: const Icon(Icons.lock_outline_rounded),
                        suffixIcon: IconButton(
                          icon: Icon(_obscure
                              ? Icons.visibility_off_outlined
                              : Icons.visibility_outlined),
                          onPressed: () =>
                              setState(() => _obscure = !_obscure),
                        ),
                      ),
                      validator: (v) =>
                          (v == null || v.isEmpty) ? '请输入密码' : null,
                    ),
                    CheckboxListTile(
                      value: _remember,
                      onChanged: _submitting
                          ? null
                          : (v) => _setRemember(v ?? false),
                      title: const Text('记住账号密码'),
                      controlAffinity: ListTileControlAffinity.leading,
                      contentPadding: EdgeInsets.zero,
                      dense: true,
                    ),
                    if (_error != null) ...[
                      const SizedBox(height: 16),
                      _ErrorBanner(message: _error!),
                    ],
                    const SizedBox(height: 24),
                    FilledButton(
                      onPressed: _submitting ? null : _submit,
                      child: _submitting
                          ? const SizedBox(
                              height: 20,
                              width: 20,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          : const Text('登录'),
                    ),
                    if (allowRegister) ...[
                      const SizedBox(height: 12),
                      TextButton(
                        onPressed: _submitting
                            ? null
                            : () => context.push('/register'),
                        child: const Text('没有账号？前往注册'),
                      ),
                    ],
                    const SizedBox(height: 8),
                    _ServerField(
                      controller: _baseUrl,
                      onSave: _saveBaseUrl,
                      usingDefault: ref.watch(usingDefaultBaseUrlProvider),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _ErrorBanner extends StatelessWidget {
  const _ErrorBanner({required this.message});

  final String message;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
      decoration: BoxDecoration(
        color: scheme.errorContainer,
        borderRadius: BorderRadius.circular(12),
      ),
      child: Row(
        children: [
          Icon(Icons.error_outline_rounded,
              size: 20, color: scheme.onErrorContainer),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              message,
              style: TextStyle(color: scheme.onErrorContainer),
            ),
          ),
        ],
      ),
    );
  }
}

class _ServerField extends StatelessWidget {
  const _ServerField({
    required this.controller,
    required this.onSave,
    required this.usingDefault,
  });

  final TextEditingController controller;
  final Future<void> Function() onSave;
  final bool usingDefault;

  @override
  Widget build(BuildContext context) {
    return ExpansionTile(
      tilePadding: EdgeInsets.zero,
      childrenPadding: const EdgeInsets.only(bottom: 8),
      leading: const Icon(Icons.dns_outlined),
      title: const Text('服务器地址'),
      subtitle: Text(
        usingDefault ? '使用默认地址（可修改）' : '已自定义',
        style: Theme.of(context).textTheme.bodySmall,
      ),
      children: [
        TextField(
          controller: controller,
          keyboardType: TextInputType.url,
          decoration: const InputDecoration(
            hintText: 'http://<服务器IP>:8066',
          ),
        ),
        const SizedBox(height: 8),
        Row(
          children: [
            Expanded(
              child: OutlinedButton(
                onPressed: () => onSave(),
                child: const Text('保存地址'),
              ),
            ),
          ],
        ),
      ],
    );
  }
}
