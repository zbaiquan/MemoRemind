import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/config/app_config.dart';
import '../../core/providers.dart';
import '../../data/models/timeline.dart';

class TimelineListState {
  const TimelineListState({
    this.items = const [],
    this.total = 0,
    this.page = 1,
    this.loadingMore = false,
  });

  final List<TimelineRecord> items;
  final int total;
  final int page;
  final bool loadingMore;

  bool get hasMore => items.length < total;

  TimelineListState copyWith({
    List<TimelineRecord>? items,
    int? total,
    int? page,
    bool? loadingMore,
  }) =>
      TimelineListState(
        items: items ?? this.items,
        total: total ?? this.total,
        page: page ?? this.page,
        loadingMore: loadingMore ?? this.loadingMore,
      );
}

/// 分类筛选：'' 表示全部
final timelineCategoryFilterProvider = StateProvider<String>((ref) => '');

final timelineListProvider =
    AsyncNotifierProvider<TimelineListController, TimelineListState>(
  TimelineListController.new,
);

class TimelineListController extends AsyncNotifier<TimelineListState> {
  @override
  Future<TimelineListState> build() async {
    final category = ref.watch(timelineCategoryFilterProvider);
    return _fetch(category, 1);
  }

  Future<TimelineListState> _fetch(String category, int page) async {
    final paged = await ref.read(timelineRepositoryProvider).list(
          category: category,
          page: page,
          pageSize: AppConfig.timelinePageSize,
        );
    return TimelineListState(
      items: paged.items,
      total: paged.total,
      page: page,
    );
  }

  Future<void> refresh() async {
    state = const AsyncLoading();
    state = await AsyncValue.guard(
      () => _fetch(ref.read(timelineCategoryFilterProvider), 1),
    );
  }

  Future<void> loadMore() async {
    final current = state.valueOrNull;
    if (current == null || current.loadingMore || !current.hasMore) return;

    state = AsyncData(current.copyWith(loadingMore: true));
    try {
      final next = await _fetch(
        ref.read(timelineCategoryFilterProvider),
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
      state = AsyncData(current.copyWith(loadingMore: false));
    }
  }

  void replaceItem(TimelineRecord record) {
    final current = state.valueOrNull;
    if (current == null) return;
    state = AsyncData(
      current.copyWith(
        items: [
          for (final item in current.items)
            if (item.id == record.id) record else item,
        ],
      ),
    );
  }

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
