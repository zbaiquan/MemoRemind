import 'package:flutter/material.dart';

import '../core/utils/datetime_ext.dart';

/// 日期时间选择控件：先选日期，再选时间
class DateTimeField extends StatelessWidget {
  const DateTimeField({
    super.key,
    required this.label,
    required this.value,
    required this.onChanged,
    this.clearable = false,
    this.enabled = true,
    this.helperText,
  });

  final String label;
  final DateTime? value;
  final ValueChanged<DateTime?> onChanged;
  final bool clearable;
  final bool enabled;
  final String? helperText;

  Future<void> _pick(BuildContext context) async {
    if (!enabled) return;
    final now = DateTime.now();
    final initial = value ?? now;
    final date = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: DateTime(now.year - 2),
      lastDate: DateTime(now.year + 5),
      helpText: '选择日期',
    );
    if (date == null || !context.mounted) return;

    final time = await showTimePicker(
      context: context,
      initialTime: TimeOfDay.fromDateTime(initial),
      helpText: '选择时间',
    );
    if (time == null) return;

    onChanged(DateTime(
      date.year,
      date.month,
      date.day,
      time.hour,
      time.minute,
    ));
  }

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final text = value == null
        ? '未设置'
        : '${value!.year}-${two(value!.month)}-${two(value!.day)} '
            '${two(value!.hour)}:${two(value!.minute)}';

    return InkWell(
      borderRadius: BorderRadius.circular(12),
      onTap: enabled ? () => _pick(context) : null,
      child: InputDecorator(
        decoration: InputDecoration(
          labelText: label,
          helperText: helperText,
          enabled: enabled,
          prefixIcon: const Icon(Icons.event_outlined),
          suffixIcon: !enabled
              ? null
              : clearable && value != null
                  ? IconButton(
                      icon: const Icon(Icons.close_rounded),
                      tooltip: '清除',
                      onPressed: () => onChanged(null),
                    )
                  : const Icon(Icons.expand_more_rounded),
        ),
        child: Text(
          text,
          style: TextStyle(
            color: value == null ? scheme.onSurfaceVariant : null,
            fontSize: 16,
          ),
        ),
      ),
    );
  }
}
