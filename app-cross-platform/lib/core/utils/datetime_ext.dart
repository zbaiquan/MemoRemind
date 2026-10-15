/// 服务端时间格式："yyyy-MM-dd HH:mm:ss"
DateTime? parseServerTime(dynamic value) {
  if (value == null) return null;
  final s = value.toString().trim();
  if (s.isEmpty) return null;
  final normalized = s.contains('T') ? s : s.replaceFirst(' ', 'T');
  return DateTime.tryParse(normalized);
}

/// 提交给服务端的时间格式
String formatServerTime(DateTime dt) {
  String two(int n) => n.toString().padLeft(2, '0');
  return '${dt.year}-${two(dt.month)}-${two(dt.day)} '
      '${two(dt.hour)}:${two(dt.minute)}:${two(dt.second)}';
}

String two(int n) => n.toString().padLeft(2, '0');

/// 友好的相对时间描述
String relativeTime(DateTime time, {DateTime? now}) {
  final base = now ?? DateTime.now();
  final target = time;
  final today = DateTime(base.year, base.month, base.day);
  final thatDay = DateTime(target.year, target.month, target.day);
  final diffDays = thatDay.difference(today).inDays;

  final hm = '${two(target.hour)}:${two(target.minute)}';
  if (diffDays == 0) return '今天 $hm';
  if (diffDays == 1) return '明天 $hm';
  if (diffDays == -1) return '昨天 $hm';
  if (diffDays > 1 && diffDays < 7) return '$diffDays 天后 $hm';
  return '${target.year}-${two(target.month)}-${two(target.day)} $hm';
}

/// 是否为过去时间
bool isPast(DateTime time, {DateTime? now}) =>
    time.isBefore(now ?? DateTime.now());
