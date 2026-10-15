import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/providers.dart';
import '../../data/models/reminder.dart';

/// 单条提醒任务详情
final reminderDetailProvider =
    FutureProvider.family<ReminderTask, int>((ref, id) async {
  return ref.read(reminderRepositoryProvider).detail(id);
});

/// 任务推送日志
final reminderLogsProvider =
    FutureProvider.family<List<PushLog>, int>((ref, id) async {
  return ref.read(reminderRepositoryProvider).logs(id);
});
