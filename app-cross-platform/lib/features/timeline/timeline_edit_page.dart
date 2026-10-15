import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/network/api_exception.dart';
import '../../core/providers.dart';
import '../../core/utils/datetime_ext.dart';
import '../../data/models/timeline.dart';
import '../../widgets/datetime_field.dart';
import '../../widgets/state_views.dart';
import '../auth/auth_controller.dart';
import 'timeline_list_controller.dart';
import 'timeline_providers.dart';

class TimelineEditPage extends ConsumerWidget {
  const TimelineEditPage({super.key, required this.recordId});

  final int recordId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final asyncRecord = ref.watch(timelineDetailProvider(recordId));

    return Scaffold(
      appBar: AppBar(title: const Text('编辑记录')),
      body: asyncRecord.when(
        loading: () => const LoadingView(),
        error: (e, _) => ErrorView(
          message: e is ApiException ? e.message : '加载失败：$e',
          onRetry: () => ref.invalidate(timelineDetailProvider(recordId)),
        ),
        data: (record) => _TimelineEditForm(record: record),
      ),
    );
  }
}

class _TimelineEditForm extends ConsumerStatefulWidget {
  const _TimelineEditForm({required this.record});

  final TimelineRecord record;

  @override
  ConsumerState<_TimelineEditForm> createState() => _TimelineEditFormState();
}

class _TimelineEditFormState extends ConsumerState<_TimelineEditForm> {
  final _formKey = GlobalKey<FormState>();
  late final TextEditingController _description;
  late final TextEditingController _metrics;
  late DateTime? _eventTime;
  late String _category;
  bool _saving = false;

  @override
  void initState() {
    super.initState();
    _description = TextEditingController(text: widget.record.eventDescription);
    _metrics = TextEditingController(text: widget.record.keyMetrics ?? '');
    _eventTime = widget.record.eventTime;
    _category = widget.record.category;
  }

  @override
  void dispose() {
    _description.dispose();
    _metrics.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    FocusScope.of(context).unfocus();
    if (!_formKey.currentState!.validate()) return;
    if (_eventTime == null) {
      ScaffoldMessenger.of(context)
          .showSnackBar(const SnackBar(content: Text('请选择事件时间')));
      return;
    }

    setState(() => _saving = true);
    try {
      await ref.read(timelineRepositoryProvider).update(widget.record.id, {
        'event_time': formatServerTime(_eventTime!),
        'event_description': _description.text.trim(),
        'key_metrics': _metrics.text.trim(),
        'category': _category,
      });

      final fresh =
          await ref.read(timelineRepositoryProvider).detail(widget.record.id);
      ref.read(timelineListProvider.notifier).replaceItem(fresh);
      ref.invalidate(timelineDetailProvider(widget.record.id));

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
    return Form(
      key: _formKey,
      child: ListView(
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
        children: [
          DateTimeField(
            label: '事件时间',
            value: _eventTime,
            onChanged: (v) => setState(() => _eventTime = v),
          ),
          const SizedBox(height: 16),
          TextFormField(
            controller: _description,
            minLines: 3,
            maxLines: 6,
            decoration: const InputDecoration(
              labelText: '事件描述',
              alignLabelWithHint: true,
            ),
            validator: (v) =>
                (v == null || v.trim().isEmpty) ? '请输入事件描述' : null,
          ),
          const SizedBox(height: 16),
          TextFormField(
            controller: _metrics,
            decoration: const InputDecoration(
              labelText: '关键指标（选填）',
              prefixIcon: Icon(Icons.insights_rounded),
              hintText: '如：体温 36.8，血压 120/80',
            ),
          ),
          const SizedBox(height: 16),
          DropdownButtonFormField<String>(
            initialValue: _category,
            decoration: const InputDecoration(labelText: '分类'),
            items: [
              for (final entry in TimelineCategory.labels.entries)
                DropdownMenuItem(value: entry.key, child: Text(entry.value)),
            ],
            onChanged: (v) => setState(() => _category = v ?? 'general'),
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
