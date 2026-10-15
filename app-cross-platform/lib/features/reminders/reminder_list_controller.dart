import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/config/app_config.dart';
import '../../core/providers.dart';
import '../../data/models/reminder.dart';

/// 提醒任务列表状态（支持分页加载更多）
class ReminderListState {
  const ReminderListState({
    this.items = const [],
    this.total = 0,
    this.page = 1,
    this.loadingMore = false,
  });

  final List<ReminderTask> items;
  final int total;
  final int page;
  final bool loadingMore;

  bool get hasMore => items.length < total;

  ReminderListState copyWith({
    List<ReminderTask>? items,
    int? total,
    int? page,
    bool? loadingMore,
  }) =>
      ReminderListState(
        items: items ?? this.items,
        total: total ?? this.total,
        page: page ?? this.page,
        loadingMore: loadingMore ?? this.loadingMore,
      );
}

/// 状态筛选：'' 表示全部
final reminderStatusFilterProvider = StateProvider<String>((ref) => '');

final reminderListProvider =
    AsyncNotifierProvider<ReminderListController, ReminderListState>(
  ReminderListController.new,
);

class ReminderListController extends AsyncNotifier<ReminderListState> {
  @override
  Future<ReminderListState> build() async {
    final status = ref.watch(reminderStatusFilterProvider);
    return _fetch(status, 1);
  }

  Future<ReminderListState> _fetch(String status, int page) async {
    final paged = await ref.read(reminderRepositoryProvider).list(
          status: status,
          page: page,
          pageSize: AppConfig.reminderPageSize,
        );
    return ReminderListState(
      items: paged.items,
      total: paged.total,
      page: page,
    );
  }

  /// 下拉刷新 / 手动重试
  Future<void> refresh() async {
    state = const AsyncLoading();
    state = await AsyncValue.guard(
      () => _fetch(ref.read(reminderStatusFilterProvider), 1),
    );
  }

  /// 滚动到底部加载更多
  Future<void> loadMore() async {
    final current = state.valueOrNull;
    if (current == null || current.loadingMore || !current.hasMore) return;

    state = AsyncData(current.copyWith(loadingMore: true));
    try {
      final next = await _fetch(
        ref.read(reminderStatusFilterProvider),
        current.page + 1,
      );
      state = AsyncData(
        current.copyWith(
          items: [...current.items, ...next.items],
          total: next.total,
          page: next.page,
          loadingMore: false,
        ),
      );
    } catch (_) {
      // 加载更多失败不阻断列表，保留已有数据
      state = AsyncData(current.copyWith(loadingMore: false));
    }
  }

  /// 本地更新单条（编辑后即时生效）
  void replaceItem(ReminderTask task) {
    final current = state.valueOrNull;
    if (current == null) return;
    state = AsyncData(
      current.copyWith(
        items: [
          for (final item in current.items)
            if (item.id == task.id) task else item,
        ],
      ),
    );
  }

  /// 本地移除单条（删除后即时生效）
  void removeItem(int id) {
    final current = state.valueOrNull;
    if (current == null) return;
    state = AsyncData(
      current.copyWith(
        items: current.items.where((e) => e.id != id).toList(),
        total: current.total > 0 ? current.total - 1 : 0,
      ),
    );
  }
}
