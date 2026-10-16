import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'update_controller.dart';
import 'update_service.dart';

/// 应用内更新弹窗：展示新版本与发布说明，支持「稍后 / 跳过此版本 / 立即更新」，
/// 并内联显示下载进度与失败重试。
class UpdateDialog extends ConsumerStatefulWidget {
  const UpdateDialog({super.key, required this.release});

  final AppRelease release;

  static Future<void> show(BuildContext context, AppRelease release) {
    return showDialog<void>(
      context: context,
      barrierDismissible: true,
      builder: (_) => UpdateDialog(release: release),
    );
  }

  @override
  ConsumerState<UpdateDialog> createState() => _UpdateDialogState();
}

class _UpdateDialogState extends ConsumerState<UpdateDialog> {
  bool _noRemind = false;

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(updateProvider);
    final phase = state.phase;

    return AlertDialog(
      title: Text('发现新版本 ${widget.release.tagName}'),
      content: SizedBox(
        width: 360,
        child: _content(state),
      ),
      actions: _actions(phase),
    );
  }

  Widget _content(UpdateState state) {
    switch (state.phase) {
      case UpdatePhase.downloading:
        return Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const SizedBox(height: 8),
            LinearProgressIndicator(
              value: state.progress <= 0 ? null : state.progress,
            ),
            const SizedBox(height: 12),
            Text('正在下载 ${(state.progress * 100).toStringAsFixed(0)}%'),
          ],
        );
      case UpdatePhase.installing:
        return const Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            SizedBox(height: 8),
            CircularProgressIndicator(),
            SizedBox(height: 16),
            Text('下载完成，正在调起系统安装…'),
          ],
        );
      case UpdatePhase.failed:
        return Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(state.message ?? '更新失败'),
            const SizedBox(height: 8),
            const Text('也可稍后前往发布页手动下载安装。'),
          ],
        );
      default:
        return _availableContent();
    }
  }

  Widget _availableContent() {
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const Text('更新内容：'),
        const SizedBox(height: 8),
        ConstrainedBox(
          constraints: const BoxConstraints(maxHeight: 200),
          child: SingleChildScrollView(
            child: Text(
              widget.release.notes.trim().isEmpty
                  ? '（本次发布未提供更新说明）'
                  : widget.release.notes,
              style: const TextStyle(height: 1.5),
            ),
          ),
        ),
        CheckboxListTile(
          contentPadding: EdgeInsets.zero,
          dense: true,
          controlAffinity: ListTileControlAffinity.leading,
          value: _noRemind,
          title: const Text('不再提醒更新'),
          onChanged: (v) => setState(() => _noRemind = v ?? false),
        ),
      ],
    );
  }

  List<Widget> _actions(UpdatePhase phase) {
    switch (phase) {
      case UpdatePhase.downloading:
        return [
          TextButton(
            onPressed: () async {
              await ref.read(updateProvider.notifier).cancelDownload();
              if (mounted) Navigator.of(context).pop();
            },
            child: const Text('取消'),
          ),
        ];
      case UpdatePhase.installing:
        return const [];
      case UpdatePhase.failed:
        return [
          TextButton(
            onPressed: () => Navigator.of(context).pop(),
            child: const Text('关闭'),
          ),
          FilledButton(
            onPressed: () => ref.read(updateProvider.notifier).startDownload(),
            child: const Text('重试'),
          ),
        ];
      default:
        return [
          TextButton(
            onPressed: () async {
              if (_noRemind) {
                await ref.read(updateProvider.notifier).setNoRemind(true);
              }
              if (mounted) Navigator.of(context).pop();
            },
            child: Text(_noRemind ? '不再提醒' : '稍后'),
          ),
          TextButton(
            onPressed: () async {
              await ref
                  .read(updateProvider.notifier)
                  .skipVersion(widget.release.version);
              if (mounted) Navigator.of(context).pop();
            },
            child: const Text('跳过此版本'),
          ),
          FilledButton(
            onPressed: () async {
              if (_noRemind) {
                await ref.read(updateProvider.notifier).setNoRemind(true);
              }
              await ref.read(updateProvider.notifier).startDownload();
            },
            child: const Text('立即更新'),
          ),
        ];
    }
  }
}
