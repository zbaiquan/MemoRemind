import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/network/api_exception.dart';
import '../../core/providers.dart';
import '../../core/utils/datetime_ext.dart';
import '../../data/models/reminder.dart';
import '../../widgets/state_views.dart';
import '../auth/auth_controller.dart';
import 'reminder_list_controller.dart';

class RemindersPage extends ConsumerStatefulWidget {
  const RemindersPage({super.key});

  @override
  ConsumerState<RemindersPage> createState() => _RemindersPageState();
}

class _RemindersPageState extends ConsumerState<RemindersPage> {
  static const _filters = <String, String>{
    '': '全部',
    'pending': '待执行',
    'completed': '已完成',
    'cancelled': '已取消',
  };

  @override
  Widget build(BuildContext context) {
    final asyncList = ref.watch(reminderListProvider);
    final filter = ref.watch(reminderStatusFilterProvider);

    return Scaffold(
      appBar: AppBar(
        title: const Text('提醒任务'),
        actions: [
          IconButton(
            tooltip: '刷新',
            icon: const Icon(Icons.refresh_rounded),
            onPressed: () =>
                ref.read(reminderListProvider.notifier).refresh(),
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
                for (final entry in _filters.entries) ...[
                  ChoiceChip(
                    label: Text(entry.value),
                    selected: filter == entry.key,
                    onSelected: (_) => ref
                        .read(reminderStatusFilterProvider.notifier)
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
          message: _messageOf(e),
          isNetwork: e is ApiException && e.isNetworkError,
          onRetry: () => ref.read(reminderListProvider.notifier).refresh(),
        ),
        data: (list) {
          if (list.items.isEmpty) {
            return EmptyState(
              icon: Icons.alarm_off_outlined,
              title: filter.isEmpty ? '还没有提醒任务' : '该状态下暂无任务',
              description: '试试用一句话录入，AI 会自动帮你拆解成多条提醒。',
              action: FilledButton.icon(
                onPressed: () => context.go('/compose'),
                icon: const Icon(Icons.auto_awesome_rounded),
                label: const Text('去录入'),
              ),
            );
          }

          return RefreshIndicator(
            onRefresh: () => ref.read(reminderListProvider.notifier).refresh(),
            child: NotificationListener<ScrollNotification>(
              onNotification: (n) {
                if (n.metrics.extentAfter < 400) {
                  ref.read(reminderListProvider.notifier).loadMore();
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
                  final task = list.items[index];
                  return _ReminderCard(
                    task: task,
                    onTap: () => context.push('/reminders/${task.id}'),
                    onAction: (action) => _handleAction(task, action),
                  );
                },
              ),
            ),
          );
        },
      ),
    );
  }

  Future<void> _handleAction(ReminderTask task, String action) async {
    switch (action) {
      case 'edit':
        await context.push('/reminders/${task.id}/edit');
        break;
      case 'cancel':
        final ok = await _confirm('取消任务', '确定要取消「${task.title}」吗？');
        if (!ok) return;
        await _run(() =>
            ref.read(reminderRepositoryProvider).cancel(task.id));
        await ref.read(reminderListProvider.notifier).refresh();
        break;
      case 'delete':
        final ok = await _confirm('删除任务', '删除后无法恢复，确定删除「${task.title}」吗？');
        if (!ok) return;
        await _run(() =>
            ref.read(reminderRepositoryProvider).delete(task.id));
        ref.read(reminderListProvider.notifier).removeItem(task.id);
        break;
    }
  }

  Future<bool> _confirm(String title, String content) async {
    return await showDialog<bool>(
          context: context,
          builder: (ctx) => AlertDialog(
            title: Text(title),
            content: Text(content),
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
        ) ??
        false;
  }

  Future<void> _run(Future<void> Function() action) async {
    try {
      await action();
      if (!mounted) return;
    } on ApiException catch (e) {
      if (e.isUnauthorized) {
        await ref.read(authProvider.notifier).handleUnauthorized();
        return;
      }
      if (!mounted) return;
      ScaffoldMessenger.of(context)
          .showSnackBar(SnackBar(content: Text(e.message)));
    }
  }

  static String _messageOf(Object e) =>
      e is ApiException ? e.message : '加载失败：$e';
}

class _ReminderCard extends StatelessWidget {
  const _ReminderCard({
    required this.task,
    required this.onTap,
    required this.onAction,
  });

  final ReminderTask task;
  final VoidCallback onTap;
  final ValueChanged<String> onAction;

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
                  Expanded(
                    child: Text(
                      task.title,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: theme.textTheme.titleMedium
                          ?.copyWith(fontWeight: FontWeight.w600),
                    ),
                  ),
                  const SizedBox(width: 8),
                  _StatusChip(status: task.status),
                  PopupMenuButton<String>(
                    tooltip: '更多',
                    onSelected: onAction,
                    itemBuilder: (ctx) => [
                      if (task.isPending)
                        const PopupMenuItem(
                          value: 'edit',
                          child: ListTile(
                            dense: true,
                            contentPadding: EdgeInsets.zero,
                            leading: Icon(Icons.edit_outlined),
                            title: Text('编辑'),
                          ),
                        ),
                      if (task.isPending)
                        const PopupMenuItem(
                          value: 'cancel',
                          child: ListTile(
                            dense: true,
                            contentPadding: EdgeInsets.zero,
                            leading: Icon(Icons.cancel_outlined),
                            title: Text('取消任务'),
                          ),
                        ),
                      const PopupMenuItem(
                        value: 'delete',
                        child: ListTile(
                          dense: true,
                          contentPadding: EdgeInsets.zero,
                          leading: Icon(Icons.delete_outline_rounded),
                          title: Text('删除'),
                        ),
                      ),
                    ],
                  ),
                ],
              ),
              const SizedBox(height: 8),
              _IconLine(
                icon: Icons.alarm_rounded,
                text: '${relativeTime(task.mainRemindTime)}'
                    ' · ${formatServerTime(task.mainRemindTime)}',
                emphasize: task.isPending && !isPast(task.mainRemindTime),
                color: scheme.primary,
              ),
              if (task.preRemindTime != null)
                _IconLine(
                  icon: Icons.notifications_none_rounded,
                  text: '提前提醒：${formatServerTime(task.preRemindTime!)}',
                ),
              if (task.location != null && task.location!.isNotEmpty)
                _IconLine(
                  icon: Icons.place_outlined,
                  text: task.location!,
                ),
              if (task.materials != null && task.materials!.isNotEmpty)
                _IconLine(
                  icon: Icons.inventory_2_outlined,
                  text: task.materials!,
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class _IconLine extends StatelessWidget {
  const _IconLine({
    required this.icon,
    required this.text,
    this.emphasize = false,
    this.color,
  });

  final IconData icon;
  final String text;
  final bool emphasize;
  final Color? color;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final c = color ?? theme.colorScheme.onSurfaceVariant;
    return Padding(
      padding: const EdgeInsets.only(top: 4, right: 8),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(icon, size: 16, color: c),
          const SizedBox(width: 6),
          Expanded(
            child: Text(
              text,
              style: theme.textTheme.bodyMedium?.copyWith(
                color: c,
                fontWeight: emphasize ? FontWeight.w600 : null,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _StatusChip extends StatelessWidget {
  const _StatusChip({required this.status});

  final String status;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    late final String label;
    late final Color fg;
    late final Color bg;

    switch (status) {
      case 'completed':
        label = '已完成';
        fg = scheme.onTertiaryContainer;
        bg = scheme.tertiaryContainer;
        break;
      case 'cancelled':
        label = '已取消';
        fg = scheme.onSurfaceVariant;
        bg = scheme.surfaceContainerHighest;
        break;
      case 'failed':
        label = '失败';
        fg = scheme.onErrorContainer;
        bg = scheme.errorContainer;
        break;
      default:
        label = '待执行';
        fg = scheme.onPrimaryContainer;
        bg = scheme.primaryContainer;
    }

    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
      decoration: BoxDecoration(
        color: bg,
        borderRadius: BorderRadius.circular(8),
      ),
      child: Text(
        label,
        style: TextStyle(fontSize: 12, color: fg, fontWeight: FontWeight.w600),
      ),
    );
  }
}
