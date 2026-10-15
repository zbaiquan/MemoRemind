import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/network/api_exception.dart';
import '../../core/providers.dart';
import '../../core/utils/datetime_ext.dart';
import '../../data/models/reminder.dart';
import '../../widgets/datetime_field.dart';
import '../../widgets/state_views.dart';
import '../auth/auth_controller.dart';
import 'reminder_list_controller.dart';
import 'reminder_providers.dart';

class ReminderEditPage extends ConsumerWidget {
  const ReminderEditPage({super.key, required this.taskId});

  final int taskId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final asyncTask = ref.watch(reminderDetailProvider(taskId));

    return Scaffold(
      appBar: AppBar(title: const Text('编辑任务')),
      body: asyncTask.when(
        loading: () => const LoadingView(),
        error: (e, _) => ErrorView(
          message: e is ApiException ? e.message : '加载失败：$e',
          onRetry: () => ref.invalidate(reminderDetailProvider(taskId)),
        ),
        data: (task) => _ReminderEditForm(task: task),
      ),
    );
  }
}

class _ReminderEditForm extends ConsumerStatefulWidget {
  const _ReminderEditForm({required this.task});

  final ReminderTask task;

  @override
  ConsumerState<_ReminderEditForm> createState() => _ReminderEditFormState();
}

class _ReminderEditFormState extends ConsumerState<_ReminderEditForm> {
  final _formKey = GlobalKey<FormState>();
  late final TextEditingController _title;
  late final TextEditingController _location;
  late final TextEditingController _materials;
  late final TextEditingController _remark;
  late DateTime? _mainTime;
  late DateTime? _preTime;
  bool _saving = false;

  bool get _timeEditable => widget.task.canEditTime;

  @override
  void initState() {
    super.initState();
    final t = widget.task;
    _title = TextEditingController(text: t.title);
    _location = TextEditingController(text: t.location ?? '');
    _materials = TextEditingController(text: t.materials ?? '');
    _remark = TextEditingController(text: t.remark ?? '');
    _mainTime = t.mainRemindTime;
    _preTime = t.preRemindTime;
  }

  @override
  void dispose() {
    _title.dispose();
    _location.dispose();
    _materials.dispose();
    _remark.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    FocusScope.of(context).unfocus();
    if (!_formKey.currentState!.validate()) return;
    if (_timeEditable && _mainTime == null) {
      ScaffoldMessenger.of(context)
          .showSnackBar(const SnackBar(content: Text('请选择主提醒时间')));
      return;
    }

    setState(() => _saving = true);
    try {
      final fields = <String, dynamic>{
        'title': _title.text.trim(),
        'location': _location.text.trim(),
        'materials': _materials.text.trim(),
        'remark': _remark.text.trim(),
      };
      if (_timeEditable) {
        fields['main_remind_time'] =
            _mainTime == null ? '' : formatServerTime(_mainTime!);
        fields['pre_remind_time'] =
            _preTime == null ? '' : formatServerTime(_preTime!);
      }

      await ref
          .read(reminderRepositoryProvider)
          .update(widget.task.id, fields);

      final fresh =
          await ref.read(reminderRepositoryProvider).detail(widget.task.id);
      ref.read(reminderListProvider.notifier).replaceItem(fresh);
      ref.invalidate(reminderDetailProvider(widget.task.id));

      if (!mounted) return;
      ScaffoldMessenger.of(context)
          .showSnackBar(const SnackBar(content: Text('已保存')));
      context.pop();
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
    final scheme = Theme.of(context).colorScheme;
    return Form(
      key: _formKey,
      child: ListView(
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
        children: [
          TextFormField(
            controller: _title,
            decoration: const InputDecoration(labelText: '任务标题'),
            validator: (v) =>
                (v == null || v.trim().isEmpty) ? '请输入任务标题' : null,
          ),
          const SizedBox(height: 16),
          if (!_timeEditable)
            Container(
              margin: const EdgeInsets.only(bottom: 12),
              padding: const EdgeInsets.all(12),
              decoration: BoxDecoration(
                color: scheme.surfaceContainerHighest,
                borderRadius: BorderRadius.circular(12),
              ),
              child: Row(
                children: [
                  Icon(Icons.info_outline_rounded,
                      size: 18, color: scheme.onSurfaceVariant),
                  const SizedBox(width: 8),
                  const Expanded(
                    child: Text('该任务已完成或已取消，仅支持修改标题、地点、材料与备注'),
                  ),
                ],
              ),
            ),
          DateTimeField(
            label: '主提醒时间',
            value: _mainTime,
            enabled: _timeEditable,
            onChanged: (v) => setState(() => _mainTime = v),
          ),
          const SizedBox(height: 16),
          DateTimeField(
            label: '前置提醒时间（选填）',
            value: _preTime,
            enabled: _timeEditable,
            clearable: true,
            helperText: '留空表示不提前提醒',
            onChanged: (v) => setState(() => _preTime = v),
          ),
          const SizedBox(height: 16),
          TextFormField(
            controller: _location,
            decoration: const InputDecoration(
              labelText: '地点（选填）',
              prefixIcon: Icon(Icons.place_outlined),
            ),
          ),
          const SizedBox(height: 16),
          TextFormField(
            controller: _materials,
            decoration: const InputDecoration(
              labelText: '所需材料（选填）',
              prefixIcon: Icon(Icons.inventory_2_outlined),
            ),
          ),
          const SizedBox(height: 16),
          TextFormField(
            controller: _remark,
            minLines: 2,
            maxLines: 4,
            decoration: const InputDecoration(
              labelText: '备注（选填）',
              alignLabelWithHint: true,
            ),
          ),
          const SizedBox(height: 24),
          FilledButton(
            onPressed: _saving ? null : _save,
            child: _saving
                ? const SizedBox(
                    height: 20,
                    width: 20,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Text('保存'),
          ),
        ],
      ),
    );
  }
}
