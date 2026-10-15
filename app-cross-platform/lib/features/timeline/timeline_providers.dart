import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/providers.dart';
import '../../data/models/timeline.dart';

/// 单条时间线记录详情
final timelineDetailProvider =
    FutureProvider.family<TimelineRecord, int>((ref, id) async {
  return ref.read(timelineRepositoryProvider).detail(id);
});
