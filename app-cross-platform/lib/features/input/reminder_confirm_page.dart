import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/api_exception.dart';
import '../../core/providers.dart';
import '../../data/models/reminder.dart';
import '../../widgets/datetime_field.dart';
import '../auth/auth_controller.dart';
import '../reminders/reminder_list_controller.dart';

/// 解析结果确认页：可逐条编辑 / 增删，再批量创建
class ReminderConfirmPage extends ConsumerStatefulWidget {
  const ReminderConfirmPage({
    super.key,
    required this.drafts,
    this.originalText,
  });

  final List<ReminderDraft> drafts;
  final String? originalText;

  @override
  ConsumerState<ReminderConfirmPage> createState() =>
      _ReminderConfirmPageState();
}

class _ReminderConfirmPageState extends ConsumerState<ReminderConfirmPage> {
  late final List<ReminderDraft> _drafts = List.of(widget.drafts);
  bool _saving = false;

  bool get _allValid =>
      _drafts.isNotEmpty && _drafts.every((d) => d.isValid);

  void _add() {
    setState(() {
      _drafts.add(
        ReminderDraft(
          mainRemindTime:
              DateTime.now().add(const Duration(hours: 1)).copyWith(second: 0),
        ),
      );
    });
  }

  void _remove(ReminderDraft draft) {
    setState(() => _drafts.remove(draft));
  }

  Future<void> _submit() async {
    if (!_allValid) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('请为每条任务填写标题与主提醒时间')),
      );
      return;
    }

    setState(() => _saving = true);
    try {
      await ref
          .read(reminderRepositoryProvider)
          .createBatch(_drafts, originalText: widget.originalText);
      await ref.read(reminderListProvider.notifier).refresh();

      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('已创建 ${_drafts.length} 条提醒任务')),
      );
      Navigator.of(context).pop(true);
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

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: Text('确认创建 · ${_drafts.length} 条任务'),
        actions: [
          IconButton(
            tooltip: '新增一条',
            icon: const Icon(Icons.add_rounded),
            onPressed: _saving ? null : _add,
          ),
        ],
      ),
      body: ListView.builder(
        padding: const EdgeInsets.fromLTRB(12, 12, 12, 24),
        itemCount: _drafts.length,
        itemBuilder: (context, index) {
          final draft = _drafts[index];
          return _ReminderDraftCard(
            key: ObjectKey(draft),
            draft: draft,
            index: index + 1,
            canRemove: _drafts.length > 1,
            onRemove: () => _remove(draft),
            onChanged: () => setState(() {}),
          );
        },
      ),
      bottomNavigationBar: SafeArea(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
          child: FilledButton.icon(
            onPressed: _saving ? null : _submit,
            icon: _saving
                ? const SizedBox(
                    height: 18,
                    width: 18,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Icon(Icons.check_rounded),
            label: Text(_saving ? '创建中…' : '确认创建'),
          ),
        ),
      ),
    );
  }
}

class _ReminderDraftCard extends StatelessWidget {
  const _ReminderDraftCard({
    super.key,
    required this.draft,
    required this.index,
    required this.canRemove,
    required this.onRemove,
    required this.onChanged,
  });

  final ReminderDraft draft;
  final int index;
  final bool canRemove;
  final VoidCallback onRemove;
  final VoidCallback onChanged;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Card(
      margin: const EdgeInsets.only(bottom: 12),
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                CircleAvatar(
                  radius: 12,
                  backgroundColor: theme.colorScheme.primaryContainer,
                  child: Text(
                    '$index',
                    style: TextStyle(
                      fontSize: 12,
                      color: theme.colorScheme.onPrimaryContainer,
                    ),
                  ),
                ),
                const SizedBox(width: 8),
                Text('提醒任务', style: theme.textTheme.titleSmall),
                const Spacer(),
                if (canRemove)
                  IconButton(
                    tooltip: '删除本条',
                    icon: const Icon(Icons.delete_outline_rounded),
                    onPressed: onRemove,
                  ),
              ],
            ),
            const SizedBox(height: 4),
            TextFormField(
              initialValue: draft.title,
              decoration: const InputDecoration(
                labelText: '任务标题',
                isDense: true,
              ),
              onChanged: (v) {
                draft.title = v;
                onChanged();
              },
            ),
            const SizedBox(height: 12),
            DateTimeField(
              label: '主提醒时间',
              value: draft.mainRemindTime,
              onChanged: (v) {
                draft.mainRemindTime = v;
                onChanged();
              },
            ),
            ExpansionTile(
              tilePadding: EdgeInsets.zero,
              childrenPadding: const EdgeInsets.only(bottom: 8),
              title: Text('更多设置', style: theme.textTheme.bodyMedium),
              children: [
                DateTimeField(
                  label: '前置提醒时间（选填）',
                  value: draft.preRemindTime,
                  clearable: true,
                  onChanged: (v) {
                    draft.preRemindTime = v;
                    onChanged();
                  },
                ),
                const SizedBox(height: 12),
                TextFormField(
                  initialValue: draft.location ?? '',
                  decoration: const InputDecoration(
                    labelText: '地点（选填）',
                    isDense: true,
                  ),
                  onChanged: (v) => draft.location = v.trim().isEmpty ? null : v,
                ),
                const SizedBox(height: 12),
                TextFormField(
                  initialValue: draft.materials ?? '',
                  decoration: const InputDecoration(
                    labelText: '所需材料（选填）',
                    isDense: true,
                  ),
                  onChanged: (v) => draft.materials = v.trim().isEmpty ? null : v,
                ),
                const SizedBox(height: 12),
                TextFormField(
                  initialValue: draft.remark ?? '',
                  minLines: 1,
                  maxLines: 3,
                  decoration: const InputDecoration(
                    labelText: '备注（选填）',
                    isDense: true,
                  ),
                  onChanged: (v) => draft.remark = v.trim().isEmpty ? null : v,
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}
