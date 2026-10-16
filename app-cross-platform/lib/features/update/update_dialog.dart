import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/providers.dart';
import 'update_controller.dart';
import 'update_service.dart';

/// 应用内更新弹窗：展示新版本与发布说明，支持「稍后 / 跳过此版本 / 立即更新」，
/// 并内联显示下载进度与失败重试。
///
/// 强制更新模式（[forced] = true）：弹窗不可关闭（点遮罩 / 返回键均无效），
/// 无「稍后 / 跳过此版本」按钮，仅保留「去下载」。为避免误配锁死 App，
/// 隐藏逃生口：连续点击标题 7 次可临时跳过（当日有效，隔天自动恢复强制）。
class UpdateDialog extends ConsumerStatefulWidget {
  const UpdateDialog({super.key, required this.release, this.forced = false});

  final AppRelease release;
  final bool forced;

  static Future<void> show(
    BuildContext context,
    AppRelease release, {
    bool forced = false,
  }) {
    return showDialog<void>(
      context: context,
      barrierDismissible: !forced,
      builder: (_) => UpdateDialog(release: release, forced: forced),
    );
  }

  @override
  ConsumerState<UpdateDialog> createState() => _UpdateDialogState();
}

class _UpdateDialogState extends ConsumerState<UpdateDialog> {
  bool _noRemind = false;

  /// 强制模式下标题被连点的次数（达到 [_bypassTapCount] 触发当日逃生口）
  int _titleTaps = 0;
  static const _bypassTapCount = 7;

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(updateProvider);
    final phase = state.phase;

    return PopScope(
      // 强制模式禁止返回键关闭弹窗
      canPop: !widget.forced,
      child: AlertDialog(
        title: _buildTitle(),
        content: SizedBox(
          width: 360,
          child: _content(state),
        ),
        actions: _actions(phase),
      ),
    );
  }

  Widget _buildTitle() {
    // 后端策略的 title 优先，为空则回退默认标题
    final custom = widget.release.title?.trim() ?? '';
    final text = Text(
      custom.isEmpty ? '发现新版本 ${widget.release.tagName}' : custom,
    );
    if (!widget.forced) return text;
    // 逃生口：连点标题 7 次临时跳过强制更新
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: _onTitleTap,
      child: text,
    );
  }

  void _onTitleTap() {
    _titleTaps++;
    if (_titleTaps >= _bypassTapCount) {
      ref
          .read(appPrefsProvider)
          .setUpdateForceBypassDate(UpdateController.todayKey());
      if (mounted) Navigator.of(context).pop();
    }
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
        // 强制模式下不提供「不再提醒」选项
        if (!widget.forced)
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
    if (widget.forced) return _forcedActions(phase);
    return _normalActions(phase);
  }

  /// 强制更新按钮：仅「去下载 / 重试 / 取消下载」，永不出现关闭类按钮
  List<Widget> _forcedActions(UpdatePhase phase) {
    switch (phase) {
      case UpdatePhase.downloading:
        return [
          TextButton(
            onPressed: () async {
              await ref.read(updateProvider.notifier).cancelDownload();
            },
            child: const Text('取消下载'),
          ),
        ];
      case UpdatePhase.installing:
        return const [];
      case UpdatePhase.failed:
        return [
          FilledButton(
            onPressed: () => ref.read(updateProvider.notifier).startDownload(),
            child: const Text('重试'),
          ),
        ];
      default:
        return [
          FilledButton(
            onPressed: () => ref.read(updateProvider.notifier).startDownload(),
            child: const Text('去下载'),
          ),
        ];
    }
  }

  List<Widget> _normalActions(UpdatePhase phase) {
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
