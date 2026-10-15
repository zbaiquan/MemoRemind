import '../../core/utils/datetime_ext.dart';

/// 提醒任务（服务端实体）
class ReminderTask {
  const ReminderTask({
    required this.id,
    required this.title,
    required this.mainRemindTime,
    this.preRemindTime,
    this.location,
    this.materials,
    this.remark,
    required this.status,
    this.originalText,
    this.createdAt,
  });

  final int id;
  final String title;
  final DateTime mainRemindTime;
  final DateTime? preRemindTime;
  final String? location;
  final String? materials;
  final String? remark;

  /// pending / completed / cancelled / failed
  final String status;
  final String? originalText;
  final DateTime? createdAt;

  factory ReminderTask.fromJson(Map<String, dynamic> json) => ReminderTask(
        id: (json['id'] as num?)?.toInt() ?? 0,
        title: (json['title'] ?? '').toString(),
        mainRemindTime: parseServerTime(json['main_remind_time']) ?? DateTime.now(),
        preRemindTime: parseServerTime(json['pre_remind_time']),
        location: _emptyToNull(json['location']),
        materials: _emptyToNull(json['materials']),
        remark: _emptyToNull(json['remark']),
        status: (json['status'] ?? 'pending').toString(),
        originalText: _emptyToNull(json['original_text']),
        createdAt: parseServerTime(json['created_at']),
      );

  bool get isPending => status == 'pending';
  bool get canEditTime => status == 'pending';

  static String? _emptyToNull(dynamic v) {
    final s = v?.toString();
    if (s == null || s.trim().isEmpty || s == 'null') return null;
    return s;
  }
}

/// AI 解析 / 手工创建的任务草稿（提交前可编辑）
class ReminderDraft {
  ReminderDraft({
    this.title = '',
    this.mainRemindTime,
    this.preRemindTime,
    this.location,
    this.materials,
    this.remark,
  });

  String title;
  DateTime? mainRemindTime;
  DateTime? preRemindTime;
  String? location;
  String? materials;
  String? remark;

  factory ReminderDraft.fromJson(Map<String, dynamic> json) => ReminderDraft(
        title: (json['title'] ?? '').toString(),
        mainRemindTime: parseServerTime(json['main_remind_time']),
        preRemindTime: parseServerTime(json['pre_remind_time']),
        location: ReminderTask._emptyToNull(json['location']),
        materials: ReminderTask._emptyToNull(json['materials']),
        remark: ReminderTask._emptyToNull(json['remark']),
      );

  Map<String, dynamic> toCreateJson() => {
        'title': title.trim(),
        'main_remind_time': mainRemindTime == null
            ? ''
            : formatServerTime(mainRemindTime!),
        'pre_remind_time':
            preRemindTime == null ? null : formatServerTime(preRemindTime!),
        'location': location,
        'materials': materials,
        'remark': remark,
      };

  ReminderDraft copy() => ReminderDraft(
        title: title,
        mainRemindTime: mainRemindTime,
        preRemindTime: preRemindTime,
        location: location,
        materials: materials,
        remark: remark,
      );

  bool get isValid => title.trim().isNotEmpty && mainRemindTime != null;
}

/// 推送日志
class PushLog {
  const PushLog({
    required this.id,
    required this.remindType,
    required this.pushTime,
    required this.status,
    this.errorMessage,
    this.retryCount = 0,
  });

  final int id;
  final String remindType; // main / pre
  final DateTime pushTime;
  final String status; // success / failed
  final String? errorMessage;
  final int retryCount;

  factory PushLog.fromJson(Map<String, dynamic> json) => PushLog(
        id: (json['id'] as num?)?.toInt() ?? 0,
        remindType: (json['remind_type'] ?? '').toString(),
        pushTime: parseServerTime(json['push_time']) ?? DateTime.now(),
        status: (json['status'] ?? '').toString(),
        errorMessage: ReminderTask._emptyToNull(json['error_message']),
        retryCount: (json['retry_count'] as num?)?.toInt() ?? 0,
      );
}
