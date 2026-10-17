import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'app.dart';
import 'core/network/proxy_resolver.dart';
import 'core/providers.dart';
import 'core/storage/app_prefs.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();

  // 任何启动期异常都不允许让应用永久停在启动画面：捕获后渲染错误页，
  // 用户至少能看到原因并选择重启（v1.1.0 曾因插件 JNI 异常卡 LOGO）。
  await runZonedGuarded(
    () async {
      // 边到边显示（Android 15+ 默认强制，显式声明以保证一致性）
      await SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge);
      SystemChrome.setSystemUIOverlayStyle(
        const SystemUiOverlayStyle(
          statusBarColor: Colors.transparent,
          systemNavigationBarColor: Colors.transparent,
        ),
      );

      // 启动时读取系统代理（Clash/V2Ray 等），供 Dio 走代理；失败静默回退直连。
      // 不 await：避免阻塞首帧，代理在首次网络请求前就绪即可。
      SystemProxy.resolve();

      final SharedPreferences prefs;
      try {
        prefs = await SharedPreferences.getInstance();
      } catch (error, stackTrace) {
        FlutterError.reportError(
          FlutterErrorDetails(
            exception: error,
            stack: stackTrace,
            library: 'main',
            context: ErrorDescription('初始化本地存储失败'),
          ),
        );
        runApp(const _StartupErrorApp());
        return;
      }

      runApp(
        ProviderScope(
          overrides: [
            appPrefsProvider.overrideWithValue(AppPrefs(prefs)),
          ],
          child: const MemoRemindApp(),
        ),
      );
    },
    (error, stackTrace) {
      FlutterError.reportError(
        FlutterErrorDetails(
          exception: error,
          stack: stackTrace,
          library: 'main',
          context: ErrorDescription('启动区未捕获异常'),
        ),
      );
      // 首帧之后的异步异常无需替换整棵组件树。
    },
  );
}

/// 启动失败兜底页：取代永久卡 LOGO 的最坏情况。
class _StartupErrorApp extends StatelessWidget {
  const _StartupErrorApp();

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      home: Scaffold(
        body: SafeArea(
          child: Center(
            child: Padding(
              padding: const EdgeInsets.all(32),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Icon(Icons.error_outline, size: 56),
                  const SizedBox(height: 16),
                  const Text(
                    '应用启动失败',
                    style: TextStyle(fontSize: 20, fontWeight: FontWeight.bold),
                  ),
                  const SizedBox(height: 8),
                  const Text(
                    '本地存储初始化异常。请尝试重启应用；若反复出现，请重新安装最新版本。',
                    textAlign: TextAlign.center,
                  ),
                  const SizedBox(height: 24),
                  FilledButton(
                    onPressed: () => SystemNavigator.pop(),
                    child: const Text('关闭应用'),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
