import '../../core/utils/datetime_ext.dart';

/// 时间线记录（服务端实体）
class TimelineRecord {
  const TimelineRecord({
    required this.id,
    required this.eventTime,
    required this.eventDescription,
    this.keyMetrics,
    this.category = 'general',
    this.originalText,
    this.createdAt,
  });

  final int id;
  final DateTime eventTime;
  final String eventDescription;
  final String? keyMetrics;
  final String category;
  final String? originalText;
  final DateTime? createdAt;

  factory TimelineRecord.fromJson(Map<String, dynamic> json) => TimelineRecord(
        id: (json['id'] as num?)?.toInt() ?? 0,
        eventTime: parseServerTime(json['event_time']) ?? DateTime.now(),
        eventDescription: (json['event_description'] ?? '').toString(),
        keyMetrics: _emptyToNull(json['key_metrics']),
        category: (json['category'] ?? 'general').toString(),
        originalText: _emptyToNull(json['original_text']),
        createdAt: parseServerTime(json['created_at']),
      );

  static String? _emptyToNull(dynamic v) {
    final s = v?.toString();
    if (s == null || s.trim().isEmpty || s == 'null') return null;
    return s;
  }
}

/// AI 解析 / 手工创建的事件草稿
class TimelineDraft {
  TimelineDraft({
    this.eventTime,
    this.eventDescription = '',
    this.keyMetrics,
    this.category = 'general',
  });

  DateTime? eventTime;
  String eventDescription;
  String? keyMetrics;
  String category;

  factory TimelineDraft.fromJson(Map<String, dynamic> json) => TimelineDraft(
        eventTime: parseServerTime(json['event_time']),
        eventDescription: (json['event_description'] ?? '').toString(),
        keyMetrics: TimelineRecord._emptyToNull(json['key_metrics']),
        category: (json['category'] ?? 'general').toString(),
      );

  Map<String, dynamic> toCreateJson() => {
        'event_time': eventTime == null ? '' : formatServerTime(eventTime!),
        'event_description': eventDescription.trim(),
        'key_metrics': keyMetrics,
        'category': category.isEmpty ? 'general' : category,
      };

  bool get isValid =>
      eventDescription.trim().isNotEmpty && eventTime != null;
}

/// 时间线分类展示辅助
class TimelineCategory {
  static const Map<String, String> labels = {
    'health': '健康',
    'work': '工作',
    'life': '生活',
    'general': '通用',
  };

  static String label(String key) => labels[key] ?? key;
}
