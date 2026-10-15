import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/network/api_exception.dart';
import '../../core/providers.dart';
import '../../core/utils/datetime_ext.dart';
import '../../data/models/timeline.dart';
import '../../widgets/state_views.dart';
import '../auth/auth_controller.dart';
import 'timeline_list_controller.dart';
import 'timeline_providers.dart';

class TimelineDetailPage extends ConsumerWidget {
  const TimelineDetailPage({super.key, required this.recordId});

  final int recordId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final asyncRecord = ref.watch(timelineDetailProvider(recordId));

    return Scaffold(
      appBar: AppBar(
        title: const Text('记录详情'),
        actions: [
          asyncRecord.maybeWhen(
            data: (record) => PopupMenuButton<String>(
              tooltip: '更多',
              onSelected: (v) async {
                if (v == 'edit') {
                  await context.push('/timeline/${record.id}/edit');
                  ref.invalidate(timelineDetailProvider(recordId));
                } else {
                  await _delete(context, ref, record);
                }
              },
              itemBuilder: (ctx) => const [
                PopupMenuItem(value: 'edit', child: Text('编辑')),
                PopupMenuItem(value: 'delete', child: Text('删除')),
              ],
            ),
            orElse: () => const SizedBox.shrink(),
          ),
        ],
      ),
      body: asyncRecord.when(
        loading: () => const LoadingView(),
        error: (e, _) => ErrorView(
          message: e is ApiException ? e.message : '加载失败：$e',
          onRetry: () => ref.invalidate(timelineDetailProvider(recordId)),
        ),
        data: (record) => RefreshIndicator(
          onRefresh: () async => ref.invalidate(timelineDetailProvider(recordId)),
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.only(top: 8, bottom: 32),
            children: [
              Card(
                child: Padding(
                  padding: const EdgeInsets.all(16),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        children: [
                          Icon(Icons.schedule_rounded,
                              size: 18,
                              color: Theme.of(context).colorScheme.primary),
                          const SizedBox(width: 8),
                          Text(
                            formatServerTime(record.eventTime),
                            style: Theme.of(context).textTheme.titleMedium,
                          ),
                          const Spacer(),
                          Chip(
                            label: Text(TimelineCategory.label(record.category)),
                            visualDensity: VisualDensity.compact,
                          ),
                        ],
                      ),
                      const SizedBox(height: 12),
                      Text(
                        record.eventDescription,
                        style: Theme.of(context)
                            .textTheme
                            .bodyLarge
                            ?.copyWith(height: 1.5),
                      ),
                    ],
                  ),
                ),
              ),
              if (record.keyMetrics?.isNotEmpty == true)
                Card(
                  child: ListTile(
                    leading: const Icon(Icons.insights_rounded),
                    title: const Text('关键指标'),
                    subtitle: Text(record.keyMetrics!),
                  ),
                ),
              if (record.originalText?.isNotEmpty == true)
                Card(
                  child: ListTile(
                    leading: const Icon(Icons.notes_rounded),
                    title: const Text('原始输入'),
                    subtitle: Text(record.originalText!),
                  ),
                ),
              if (record.createdAt != null)
                Card(
                  child: ListTile(
                    leading: const Icon(Icons.access_time_rounded),
                    title: const Text('创建时间'),
                    subtitle: Text(formatServerTime(record.createdAt!)),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }

  Future<void> _delete(
    BuildContext context,
    WidgetRef ref,
    TimelineRecord record,
  ) async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('删除记录'),
        content: Text('删除后无法恢复，确定删除「${record.eventDescription}」吗？'),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(ctx).pop(true),
            child: const Text('确定'),
          ),
        ],
      ),
    );
    if (ok != true) return;

    try {
      await ref.read(timelineRepositoryProvider).delete(record.id);
      ref.read(timelineListProvider.notifier).removeItem(record.id);
      if (context.mounted) context.pop();
    } on ApiException catch (e) {
      if (e.isUnauthorized) {
        await ref.read(authProvider.notifier).handleUnauthorized();
        return;
      }
      if (context.mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text(e.message)));
      }
    }
  }
}
