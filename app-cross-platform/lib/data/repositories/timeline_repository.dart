import '../../core/network/api_client.dart';
import '../models/paged.dart';
import '../models/timeline.dart';

class TimelineRepository {
  TimelineRepository(this._api);

  final ApiClient _api;

  /// AI 解析自然语言为事件草稿
  Future<List<TimelineDraft>> parse(String text) async {
    final r = await _api.postForm('/api/timeline/parse', {'text': text});
    final data = ApiClient.dataMap(r);
    final events = data['events'];
    if (events is! List) return [];
    return events
        .whereType<Map>()
        .map((e) => TimelineDraft.fromJson(e.cast<String, dynamic>()))
        .toList();
  }

  /// 批量入库（AI 解析确认后提交）
  Future<int> createBatch(
    List<TimelineDraft> drafts, {
    String? originalText,
  }) async {
    final r = await _api.postJson('/api/timeline/batch', {
      'events': drafts.map((d) => d.toCreateJson()).toList(),
      'original_text': originalText,
    });
    return (ApiClient.bodyMap(r)['count'] as num?)?.toInt() ?? drafts.length;
  }

  Future<int> createOne(TimelineDraft draft) async {
    final r = await _api.postForm('/api/timeline', draft.toCreateJson());
    return (ApiClient.bodyMap(r)['record_id'] as num?)?.toInt() ?? 0;
  }

  Future<Paged<TimelineRecord>> list({
    String? category,
    int page = 1,
    required int pageSize,
  }) async {
    final r = await _api.get('/api/timeline', query: {
      if (category != null && category.isNotEmpty) 'category': category,
      'page': page,
      'page_size': pageSize,
    });
    final data = ApiClient.dataMap(r);
    final items = (data['items'] as List? ?? const [])
        .whereType<Map>()
        .map((e) => TimelineRecord.fromJson(e.cast<String, dynamic>()))
        .toList();
    return Paged(
      items: items,
      total: (data['total'] as num?)?.toInt() ?? items.length,
      page: (data['page'] as num?)?.toInt() ?? page,
      pageSize: (data['page_size'] as num?)?.toInt() ?? pageSize,
    );
  }

  Future<TimelineRecord> detail(int id) async {
    final r = await _api.get('/api/timeline/$id');
    return TimelineRecord.fromJson(ApiClient.dataMap(r));
  }

  Future<void> update(int id, Map<String, dynamic> fields) async {
    await _api.putForm('/api/timeline/$id', fields);
  }

  Future<void> delete(int id) async {
    await _api.delete('/api/timeline/$id');
  }
}
