import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/api_exception.dart';
import '../../core/providers.dart';
import '../../data/models/timeline.dart';
import '../../widgets/datetime_field.dart';
import '../auth/auth_controller.dart';
import '../timeline/timeline_list_controller.dart';

/// 时间线解析结果确认页
class TimelineConfirmPage extends ConsumerStatefulWidget {
  const TimelineConfirmPage({
    super.key,
    required this.drafts,
    this.originalText,
  });

  final List<TimelineDraft> drafts;
  final String? originalText;

  @override
  ConsumerState<TimelineConfirmPage> createState() =>
      _TimelineConfirmPageState();
}

class _TimelineConfirmPageState extends ConsumerState<TimelineConfirmPage> {
  late final List<TimelineDraft> _drafts = List.of(widget.drafts);
  bool _saving = false;

  bool get _allValid =>
      _drafts.isNotEmpty && _drafts.every((d) => d.isValid);

  void _add() {
    setState(() {
      _drafts.add(
        TimelineDraft(
          eventTime: DateTime.now().copyWith(second: 0),
        ),
      );
    });
  }

  void _remove(TimelineDraft draft) {
    setState(() => _drafts.remove(draft));
  }

  Future<void> _submit() async {
    if (!_allValid) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('请为每条记录填写事件时间与描述')),
      );
      return;
    }

    setState(() => _saving = true);
    try {
      await ref
          .read(timelineRepositoryProvider)
          .createBatch(_drafts, originalText: widget.originalText);
      await ref.read(timelineListProvider.notifier).refresh();

      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('已创建 ${_drafts.length} 条时间线记录')),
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
        title: Text('确认创建 · ${_drafts.length} 条记录'),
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
          return _TimelineDraftCard(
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

class _TimelineDraftCard extends StatelessWidget {
  const _TimelineDraftCard({
    super.key,
    required this.draft,
    required this.index,
    required this.canRemove,
    required this.onRemove,
    required this.onChanged,
  });

  final TimelineDraft draft;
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
                Text('事件记录', style: theme.textTheme.titleSmall),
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
            DateTimeField(
              label: '事件时间',
              value: draft.eventTime,
              onChanged: (v) {
                draft.eventTime = v;
                onChanged();
              },
            ),
            const SizedBox(height: 12),
            TextFormField(
              initialValue: draft.eventDescription,
              minLines: 2,
              maxLines: 4,
              decoration: const InputDecoration(
                labelText: '事件描述',
                isDense: true,
              ),
              onChanged: (v) {
                draft.eventDescription = v;
                onChanged();
              },
            ),
            ExpansionTile(
              tilePadding: EdgeInsets.zero,
              childrenPadding: const EdgeInsets.only(bottom: 8),
              title: Text('更多设置', style: theme.textTheme.bodyMedium),
              children: [
                TextFormField(
                  initialValue: draft.keyMetrics ?? '',
                  decoration: const InputDecoration(
                    labelText: '关键指标（选填）',
                    isDense: true,
                    hintText: '如：体温 36.8，血压 120/80',
                  ),
                  onChanged: (v) =>
                      draft.keyMetrics = v.trim().isEmpty ? null : v,
                ),
                const SizedBox(height: 12),
                DropdownButtonFormField<String>(
                  initialValue: draft.category,
                  decoration: const InputDecoration(
                    labelText: '分类',
                    isDense: true,
                  ),
                  items: [
                    for (final entry in TimelineCategory.labels.entries)
                      DropdownMenuItem(
                        value: entry.key,
                        child: Text(entry.value),
                      ),
                  ],
                  onChanged: (v) {
                    draft.category = v ?? 'general';
                    onChanged();
                  },
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}
