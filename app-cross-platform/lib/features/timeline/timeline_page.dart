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

class TimelinePage extends ConsumerStatefulWidget {
  const TimelinePage({super.key});

  @override
  ConsumerState<TimelinePage> createState() => _TimelinePageState();
}

class _TimelinePageState extends ConsumerState<TimelinePage> {
  @override
  Widget build(BuildContext context) {
    final asyncList = ref.watch(timelineListProvider);
    final filter = ref.watch(timelineCategoryFilterProvider);

    final filters = <String, String>{'': '全部', ...TimelineCategory.labels};

    return Scaffold(
      appBar: AppBar(
        title: const Text('时间线'),
        actions: [
          IconButton(
            tooltip: '刷新',
            icon: const Icon(Icons.refresh_rounded),
            onPressed: () =>
                ref.read(timelineListProvider.notifier).refresh(),
          ),
        ],
        bottom: PreferredSize(
          preferredSize: const Size.fromHeight(52),
          child: SizedBox(
            height: 52,
            child: ListView(
              scrollDirection: Axis.horizontal,
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
              children: [
                for (final entry in filters.entries) ...[
                  ChoiceChip(
                    label: Text(entry.value),
                    selected: filter == entry.key,
                    onSelected: (_) => ref
                        .read(timelineCategoryFilterProvider.notifier)
                        .state = entry.key,
                  ),
                  const SizedBox(width: 8),
                ],
              ],
            ),
          ),
        ),
      ),
      body: asyncList.when(
        loading: () => const LoadingView(),
        error: (e, _) => ErrorView(
          message: e is ApiException ? e.message : '加载失败：$e',
          isNetwork: e is ApiException && e.isNetworkError,
          onRetry: () => ref.read(timelineListProvider.notifier).refresh(),
        ),
        data: (list) {
          if (list.items.isEmpty) {
            return EmptyState(
              icon: Icons.timeline_rounded,
              title: filter.isEmpty ? '还没有时间线记录' : '该分类下暂无记录',
              description: '用一句话记录今天发生的事，AI 会自动提炼结构与关键指标。',
              action: FilledButton.icon(
                onPressed: () => context.go('/compose'),
                icon: const Icon(Icons.auto_awesome_rounded),
                label: const Text('去录入'),
              ),
            );
          }
          return RefreshIndicator(
            onRefresh: () => ref.read(timelineListProvider.notifier).refresh(),
            child: NotificationListener<ScrollNotification>(
              onNotification: (n) {
                if (n.metrics.extentAfter < 400) {
                  ref.read(timelineListProvider.notifier).loadMore();
                }
                return false;
              },
              child: ListView.builder(
                physics: const AlwaysScrollableScrollPhysics(),
                padding: const EdgeInsets.only(top: 4, bottom: 24),
                itemCount: list.items.length + (list.hasMore ? 1 : 0),
                itemBuilder: (context, index) {
                  if (index >= list.items.length) {
                    return const Padding(
                      padding: EdgeInsets.symmetric(vertical: 20),
                      child: Center(
                        child: SizedBox(
                          height: 22,
                          width: 22,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        ),
                      ),
                    );
                  }
                  final record = list.items[index];
                  return _TimelineCard(
                    record: record,
                    onTap: () => context.push('/timeline/${record.id}'),
                    onEdit: () => context.push('/timeline/${record.id}/edit'),
                    onDelete: () => _delete(record),
                  );
                },
              ),
            ),
          );
        },
      ),
    );
  }

  Future<void> _delete(TimelineRecord record) async {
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
    } on ApiException catch (e) {
      if (e.isUnauthorized) {
        await ref.read(authProvider.notifier).handleUnauthorized();
        return;
      }
      if (mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text(e.message)));
      }
    }
  }
}

class _TimelineCard extends StatelessWidget {
  const _TimelineCard({
    required this.record,
    required this.onTap,
    required this.onEdit,
    required this.onDelete,
  });

  final TimelineRecord record;
  final VoidCallback onTap;
  final VoidCallback onEdit;
  final VoidCallback onDelete;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;

    return Card(
      child: InkWell(
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.fromLTRB(16, 12, 8, 12),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  Icon(Icons.schedule_rounded, size: 16, color: scheme.primary),
                  const SizedBox(width: 6),
                  Expanded(
                    child: Text(
                      '${relativeTime(record.eventTime)}'
                      ' · ${formatServerTime(record.eventTime)}',
                      style: theme.textTheme.bodyMedium
                          ?.copyWith(color: scheme.primary),
                    ),
                  ),
                  _CategoryChip(category: record.category),
                  PopupMenuButton<String>(
                    tooltip: '更多',
                    onSelected: (v) => v == 'edit' ? onEdit() : onDelete(),
                    itemBuilder: (ctx) => const [
                      PopupMenuItem(value: 'edit', child: Text('编辑')),
                      PopupMenuItem(value: 'delete', child: Text('删除')),
                    ],
                  ),
                ],
              ),
              const SizedBox(height: 8),
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: Text(
                  record.eventDescription,
                  style: theme.textTheme.titleMedium,
                ),
              ),
              if (record.keyMetrics?.isNotEmpty == true) ...[
                const SizedBox(height: 6),
                Row(
                  children: [
                    Icon(Icons.insights_rounded,
                        size: 16, color: scheme.onSurfaceVariant),
                    const SizedBox(width: 6),
                    Expanded(
                      child: Text(
                        record.keyMetrics!,
                        style: theme.textTheme.bodyMedium
                            ?.copyWith(color: scheme.onSurfaceVariant),
                      ),
                    ),
                  ],
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}

class _CategoryChip extends StatelessWidget {
  const _CategoryChip({required this.category});

  final String category;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
      decoration: BoxDecoration(
        color: scheme.secondaryContainer,
        borderRadius: BorderRadius.circular(8),
      ),
      child: Text(
        TimelineCategory.label(category),
        style: TextStyle(
          fontSize: 12,
          color: scheme.onSecondaryContainer,
          fontWeight: FontWeight.w600,
        ),
      ),
    );
  }
}
