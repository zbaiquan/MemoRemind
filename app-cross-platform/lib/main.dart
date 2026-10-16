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

  final prefs = await SharedPreferences.getInstance();

  runApp(
    ProviderScope(
      overrides: [
        appPrefsProvider.overrideWithValue(AppPrefs(prefs)),
      ],
      child: const MemoRemindApp(),
    ),
  );
}
