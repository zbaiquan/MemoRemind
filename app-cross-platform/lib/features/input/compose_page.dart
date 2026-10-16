import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/api_exception.dart';
import '../../core/providers.dart';
import '../../data/models/reminder.dart';
import '../../data/models/timeline.dart';
import '../asr/speech_engine.dart';
import '../auth/auth_controller.dart';
import 'reminder_confirm_page.dart';
import 'timeline_confirm_page.dart';

class ComposePage extends ConsumerStatefulWidget {
  const ComposePage({super.key});

  @override
  ConsumerState<ComposePage> createState() => _ComposePageState();
}

class _ComposePageState extends ConsumerState<ComposePage> {
  final _text = TextEditingController();

  /// 0 = 提醒任务，1 = 时间线
  int _tab = 0;
  bool _busy = false;
  bool _listening = false;
  String? _error;

  @override
  void dispose() {
    _text.dispose();
    super.dispose();
  }

  Future<void> _toggleMic() async {
    final speech = ref.read(speechEngineProvider);
    if (_listening) {
      await speech.stop();
      if (mounted) setState(() => _listening = false);
      return;
    }

    final ok = await speech.ensureAvailable();
    if (!ok) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              '无法使用语音识别：${speech.lastFailureReason ?? '未知原因'}，'
              '可改用文字输入，或在「我的 → 语音识别引擎」切换引擎'
              '（详细日志见 logcat 过滤 [ASR]）',
            ),
            duration: const Duration(seconds: 5),
          ),
        );
      }
      return;
    }

    setState(() => _listening = true);
    try {
      await speech.start(
        onResult: (text, isFinal) {
          if (!mounted) return;
          setState(() {
            _text.value = TextEditingValue(
              text: text,
              selection: TextSelection.fromPosition(
                TextPosition(offset: text.length),
              ),
            );
            if (isFinal) _listening = false;
          });
          if (isFinal) {
            // 一句话结束后自动停止录音，防止后续空结果/噪声覆盖已识别文本，
            // 让用户有时间核对并点击「AI 解析并创建」。
            speech.stop();
          }
        },
      );
    } catch (e) {
      if (mounted) {
        setState(() => _listening = false);
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('启动语音监听失败: $e')),
        );
      }
    }
  }

  Future<void> _parse() async {
    FocusScope.of(context).unfocus();
    final text = _text.text.trim();
    if (text.isEmpty) {
      ScaffoldMessenger.of(context)
          .showSnackBar(const SnackBar(content: Text('请先输入或说出要记录的内容')));
      return;
    }

    setState(() {
      _busy = true;
      _error = null;
    });

    try {
      if (_tab == 0) {
        final drafts =
            await ref.read(reminderRepositoryProvider).parse(text);
        if (!mounted) return;
        if (drafts.isEmpty) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(content: Text('没有识别出提醒任务，可尝试换个说法')),
          );
          return;
        }
        final created = await Navigator.of(context).push<bool>(
          MaterialPageRoute(
            builder: (_) =>
                ReminderConfirmPage(drafts: drafts, originalText: text),
          ),
        );
        if (created == true) _text.clear();
      } else {
        final drafts =
            await ref.read(timelineRepositoryProvider).parse(text);
        if (!mounted) return;
        if (drafts.isEmpty) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(content: Text('没有识别出事件记录，可尝试换个说法')),
          );
          return;
        }
        final created = await Navigator.of(context).push<bool>(
          MaterialPageRoute(
            builder: (_) =>
                TimelineConfirmPage(drafts: drafts, originalText: text),
          ),
        );
        if (created == true) _text.clear();
      }
    } on ApiException catch (e) {
      if (e.isUnauthorized) {
        await ref.read(authProvider.notifier).handleUnauthorized();
        return;
      }
      if (mounted) setState(() => _error = e.message);
    } catch (e) {
      if (mounted) setState(() => _error = '解析失败：$e');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _manual() async {
    FocusScope.of(context).unfocus();
    final defaultTime =
        DateTime.now().add(const Duration(hours: 1)).copyWith(second: 0, millisecond: 0);

    if (_tab == 0) {
      final created = await Navigator.of(context).push<bool>(
        MaterialPageRoute(
          builder: (_) => ReminderConfirmPage(
            drafts: [ReminderDraft(mainRemindTime: defaultTime)],
            originalText: null,
          ),
        ),
      );
      if (created == true) _text.clear();
    } else {
      final created = await Navigator.of(context).push<bool>(
        MaterialPageRoute(
          builder: (_) => TimelineConfirmPage(
            drafts: [TimelineDraft(eventTime: defaultTime)],
            originalText: null,
          ),
        ),
      );
      if (created == true) _text.clear();
    }
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);

    return Scaffold(
      appBar: AppBar(title: const Text('智能录入')),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 32),
        children: [
          SegmentedButton<int>(
            segments: const [
              ButtonSegment(
                value: 0,
                label: Text('提醒任务'),
                icon: Icon(Icons.alarm_add_rounded),
              ),
              ButtonSegment(
                value: 1,
                label: Text('时间线记录'),
                icon: Icon(Icons.timeline_rounded),
              ),
            ],
            selected: {_tab},
            onSelectionChanged: _busy
                ? null
                : (s) => setState(() => _tab = s.first),
          ),
          const SizedBox(height: 16),
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  TextField(
                    controller: _text,
                    minLines: 5,
                    maxLines: 10,
                    textInputAction: TextInputAction.newline,
                    decoration: InputDecoration(
                      border: InputBorder.none,
                      filled: false,
                      hintText: _tab == 0
                          ? '例如：明天早上 8 点开会，提前 30 分钟提醒我；下午 3 点去接孩子'
                          : '例如：今天早上体温 36.8，血压 120/80；晚上跑了 5 公里',
                    ),
                  ),
                  Row(
                    children: [
                      IconButton.filledTonal(
                        tooltip: _listening ? '停止录音' : '语音输入',
                        onPressed: _busy ? null : _toggleMic,
                        icon: Icon(
                          _listening ? Icons.stop_rounded : Icons.mic_none_rounded,
                        ),
                      ),
                      const SizedBox(width: 8),
                      if (_listening)
                        Expanded(
                          child: Text(
                            '正在聆听…请说出内容',
                            style: TextStyle(color: theme.colorScheme.error),
                          ),
                        )
                      else
                        Expanded(
                          child: Text(
                            '支持一句话包含多条内容，AI 会自动拆解',
                            style: TextStyle(
                              color: theme.colorScheme.onSurfaceVariant,
                              fontSize: 12,
                            ),
                          ),
                        ),
                    ],
                  ),
                ],
              ),
            ),
          ),
          if (_error != null) ...[
            const SizedBox(height: 12),
            Container(
              padding: const EdgeInsets.all(12),
              decoration: BoxDecoration(
                color: theme.colorScheme.errorContainer,
                borderRadius: BorderRadius.circular(12),
              ),
              child: Row(
                children: [
                  Icon(Icons.error_outline_rounded,
                      size: 20, color: theme.colorScheme.onErrorContainer),
                  const SizedBox(width: 8),
                  Expanded(
                    child: Text(
                      _error!,
                      style: TextStyle(color: theme.colorScheme.onErrorContainer),
                    ),
                  ),
                ],
              ),
            ),
          ],
          const SizedBox(height: 20),
          FilledButton.icon(
            onPressed: _busy ? null : _parse,
            icon: _busy
                ? const SizedBox(
                    height: 18,
                    width: 18,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Icon(Icons.auto_awesome_rounded),
            label: Text(_busy ? 'AI 解析中…' : 'AI 解析并创建'),
          ),
          const SizedBox(height: 8),
          OutlinedButton.icon(
            onPressed: _busy ? null : _manual,
            icon: const Icon(Icons.edit_note_rounded),
            label: const Text('手动添加一条'),
          ),
          const SizedBox(height: 20),
          Card(
            color: theme.colorScheme.surfaceContainerHighest,
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Icon(Icons.tips_and_updates_outlined,
                          size: 18, color: theme.colorScheme.primary),
                      const SizedBox(width: 8),
                      Text('使用提示',
                          style: theme.textTheme.titleSmall),
                    ],
                  ),
                  const SizedBox(height: 8),
                  const Text(
                    '· 时间描述尽量具体，如「明天下午 3 点」\n'
                    '· 提到「提前 X 分钟/天」会自动生成前置提醒\n'
                    '· 提醒到期后由后端推送到你配置的飞书/钉钉 WebHook\n'
                    '· 语音输入在端侧本地识别，无需联网到本服务',
                    style: TextStyle(height: 1.6),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}
