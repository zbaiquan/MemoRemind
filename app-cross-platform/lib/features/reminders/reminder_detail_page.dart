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
import 'reminder_providers.dart';

class ReminderDetailPage extends ConsumerWidget {
  const ReminderDetailPage({super.key, required this.taskId});

  final int taskId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final asyncTask = ref.watch(reminderDetailProvider(taskId));

    return Scaffold(
      appBar: AppBar(
        title: const Text('任务详情'),
        actions: [
          asyncTask.maybeWhen(
            data: (task) => PopupMenuButton<String>(
              tooltip: '更多',
              onSelected: (value) => _handleAction(context, ref, task, value),
              itemBuilder: (ctx) => [
                if (task.isPending)
                  const PopupMenuItem(value: 'edit', child: Text('编辑')),
                if (task.isPending)
                  const PopupMenuItem(value: 'cancel', child: Text('取消任务')),
                const PopupMenuItem(value: 'delete', child: Text('删除')),
              ],
            ),
            orElse: () => const SizedBox.shrink(),
          ),
        ],
      ),
      body: asyncTask.when(
        loading: () => const LoadingView(),
        error: (e, _) => ErrorView(
          message: _message(e),
          isNetwork: e is ApiException && e.isNetworkError,
          onRetry: () => ref.invalidate(reminderDetailProvider(taskId)),
        ),
        data: (task) => RefreshIndicator(
          onRefresh: () async => ref.invalidate(reminderDetailProvider(taskId)),
          child: ListView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.only(bottom: 32),
            children: [
              _HeaderCard(task: task),
              _InfoCard(task: task),
              _LogsCard(taskId: taskId),
            ],
          ),
        ),
      ),
    );
  }

  Future<void> _handleAction(
    BuildContext context,
    WidgetRef ref,
    ReminderTask task,
    String action,
  ) async {
    switch (action) {
      case 'edit':
        await context.push('/reminders/${task.id}/edit');
        ref.invalidate(reminderDetailProvider(taskId));
        break;
      case 'cancel':
        final ok = await _confirm(context, '取消任务', '确定取消「${task.title}」吗？');
        if (!ok || !context.mounted) return;
        await _guarded(ref, context,
            () => ref.read(reminderRepositoryProvider).cancel(task.id));
        ref.invalidate(reminderDetailProvider(taskId));
        await ref.read(reminderListProvider.notifier).refresh();
        break;
      case 'delete':
        final ok =
            await _confirm(context, '删除任务', '删除后无法恢复，确定删除「${task.title}」吗？');
        if (!ok || !context.mounted) return;
        await _guarded(ref, context,
            () => ref.read(reminderRepositoryProvider).delete(task.id));
        ref.read(reminderListProvider.notifier).removeItem(task.id);
        if (context.mounted) context.pop();
        break;
    }
  }

  static Future<bool> _confirm(
    BuildContext context,
    String title,
    String content,
  ) async {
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

  static Future<void> _guarded(
    WidgetRef ref,
    BuildContext context,
    Future<void> Function() action,
  ) async {
    try {
      await action();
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

  static String _message(Object e) =>
      e is ApiException ? e.message : '加载失败：$e';
}

class _HeaderCard extends StatelessWidget {
  const _HeaderCard({required this.task});

  final ReminderTask task;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              task.title,
              style: theme.textTheme.titleLarge
                  ?.copyWith(fontWeight: FontWeight.w600),
            ),
            const SizedBox(height: 12),
            Row(
              children: [
                Icon(Icons.alarm_rounded, size: 18, color: scheme.primary),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    '${relativeTime(task.mainRemindTime)}'
                    ' · ${formatServerTime(task.mainRemindTime)}',
                    style: theme.textTheme.titleMedium,
                  ),
                ),
              ],
            ),
            if (task.preRemindTime != null) ...[
              const SizedBox(height: 6),
              Row(
                children: [
                  Icon(Icons.notifications_none_rounded,
                      size: 18, color: scheme.onSurfaceVariant),
                  const SizedBox(width: 8),
                  Text(
                    '提前提醒：${formatServerTime(task.preRemindTime!)}',
                    style: theme.textTheme.bodyMedium
                        ?.copyWith(color: scheme.onSurfaceVariant),
                  ),
                ],
              ),
            ],
          ],
        ),
      ),
    );
  }
}

class _InfoCard extends StatelessWidget {
  const _InfoCard({required this.task});

  final ReminderTask task;

  @override
  Widget build(BuildContext context) {
    final rows = <(String, String)>[
      ('状态', _statusLabel(task.status)),
      if (task.location?.isNotEmpty == true) ('地点', task.location!),
      if (task.materials?.isNotEmpty == true) ('所需材料', task.materials!),
      if (task.remark?.isNotEmpty == true) ('备注', task.remark!),
      if (task.originalText?.isNotEmpty == true) ('原始输入', task.originalText!),
      if (task.createdAt != null) ('创建时间', formatServerTime(task.createdAt!)),
    ];

    return Card(
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
        child: Column(
          children: [
            for (final row in rows)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 10),
                child: Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    SizedBox(
                      width: 84,
                      child: Text(
                        row.$1,
                        style: TextStyle(
                          color: Theme.of(context).colorScheme.onSurfaceVariant,
                        ),
                      ),
                    ),
                    Expanded(child: Text(row.$2)),
                  ],
                ),
              ),
          ],
        ),
      ),
    );
  }

  static String _statusLabel(String status) {
    switch (status) {
      case 'completed':
        return '已完成';
      case 'cancelled':
        return '已取消';
      case 'failed':
        return '推送失败';
      default:
        return '待执行';
    }
  }
}

class _LogsCard extends ConsumerWidget {
  const _LogsCard({required this.taskId});

  final int taskId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final asyncLogs = ref.watch(reminderLogsProvider(taskId));

    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                const Icon(Icons.history_rounded, size: 20),
                const SizedBox(width: 8),
                Text(
                  '推送日志',
                  style: Theme.of(context).textTheme.titleMedium,
                ),
              ],
            ),
            const SizedBox(height: 4),
            asyncLogs.when(
              loading: () => const Padding(
                padding: EdgeInsets.symmetric(vertical: 12),
                child: LinearProgressIndicator(),
              ),
              error: (e, _) => Padding(
                padding: const EdgeInsets.symmetric(vertical: 12),
                child: Text('日志加载失败：${e is ApiException ? e.message : e}'),
              ),
              data: (logs) {
                if (logs.isEmpty) {
                  return Padding(
                    padding: const EdgeInsets.symmetric(vertical: 12),
                    child: Text(
                      '暂无推送记录（任务到期推送后会产生日志）',
                      style: TextStyle(
                        color: Theme.of(context).colorScheme.onSurfaceVariant,
                      ),
                    ),
                  );
                }
                return Column(
                  children: [
                    for (final log in logs) _LogTile(log: log),
                  ],
                );
              },
            ),
          ],
        ),
      ),
    );
  }
}

class _LogTile extends StatelessWidget {
  const _LogTile({required this.log});

  final PushLog log;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final ok = log.status == 'success';
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 8),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(
            ok ? Icons.check_circle_outline_rounded : Icons.error_outline_rounded,
            size: 18,
            color: ok ? scheme.primary : scheme.error,
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  '${log.remindType == 'pre' ? '前置提醒' : '主提醒'} · '
                  '${formatServerTime(log.pushTime)}',
                  style: Theme.of(context).textTheme.bodyMedium,
                ),
                if (log.errorMessage?.isNotEmpty == true)
                  Padding(
                    padding: const EdgeInsets.only(top: 2),
                    child: Text(
                      '失败原因：${log.errorMessage}'
                      '${log.retryCount > 0 ? '（已重试 ${log.retryCount} 次）' : ''}',
                      style: TextStyle(fontSize: 12, color: scheme.error),
                    ),
                  ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
