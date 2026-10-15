import '../../core/network/api_client.dart';
import '../models/paged.dart';
import '../models/reminder.dart';

class ReminderRepository {
  ReminderRepository(this._api);

  final ApiClient _api;

  /// AI 解析自然语言为任务草稿
  Future<List<ReminderDraft>> parse(String text) async {
    final r = await _api.postForm('/api/reminders/parse', {'text': text});
    final data = ApiClient.dataMap(r);
    final tasks = data['tasks'];
    if (tasks is! List) return [];
    return tasks
        .whereType<Map>()
        .map((e) => ReminderDraft.fromJson(e.cast<String, dynamic>()))
        .toList();
  }

  /// 批量创建（AI 解析确认后提交）
  Future<int> createBatch(
    List<ReminderDraft> drafts, {
    String? originalText,
  }) async {
    final r = await _api.postJson('/api/reminders/batch', {
      'tasks': drafts.map((d) => d.toCreateJson()).toList(),
      'original_text': originalText,
    });
    return (ApiClient.bodyMap(r)['count'] as num?)?.toInt() ?? drafts.length;
  }

  /// 创建单条
  Future<int> createOne(ReminderDraft draft) async {
    final r = await _api.postForm('/api/reminders', {
      'title': draft.title.trim(),
      ...draft.toCreateJson(),
    });
    return (ApiClient.bodyMap(r)['task_id'] as num?)?.toInt() ?? 0;
  }

  Future<Paged<ReminderTask>> list({
    String? status,
    int page = 1,
    required int pageSize,
  }) async {
    final r = await _api.get('/api/reminders', query: {
      if (status != null && status.isNotEmpty) 'status': status,
      'page': page,
      'page_size': pageSize,
    });
    final data = ApiClient.dataMap(r);
    final items = (data['items'] as List? ?? const [])
        .whereType<Map>()
        .map((e) => ReminderTask.fromJson(e.cast<String, dynamic>()))
        .toList();
    return Paged(
      items: items,
      total: (data['total'] as num?)?.toInt() ?? items.length,
      page: (data['page'] as num?)?.toInt() ?? page,
      pageSize: (data['page_size'] as num?)?.toInt() ?? pageSize,
    );
  }

  Future<ReminderTask> detail(int id) async {
    final r = await _api.get('/api/reminders/$id');
    return ReminderTask.fromJson(ApiClient.dataMap(r));
  }

  Future<void> update(int id, Map<String, dynamic> fields) async {
    await _api.putForm('/api/reminders/$id', fields);
  }

  Future<void> cancel(int id) async {
    await _api.postForm('/api/reminders/$id/cancel', const {});
  }

  Future<void> delete(int id) async {
    await _api.delete('/api/reminders/$id');
  }

  Future<List<PushLog>> logs(int id) async {
    final r = await _api.get('/api/reminders/$id/logs');
    final body = ApiClient.bodyMap(r);
    final list = body['data'];
    if (list is! List) return [];
    return list
        .whereType<Map>()
        .map((e) => PushLog.fromJson(e.cast<String, dynamic>()))
        .toList();
  }
}
