package com.zbaiquan.memoremind

import android.net.Proxy
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.net.ProxySelector
import java.net.URI

class MainActivity : FlutterActivity() {

    private val proxyChannel = "com.zbaiquan.memoremind/proxy"

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, proxyChannel)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "getSystemProxy" -> result.success(getSystemProxy())
                    else -> result.notImplemented()
                }
            }
    }

    /**
     * 返回当前系统为给定目标地址选中的 HTTP 代理，形如 `host:port`；
     * 无代理或解析失败返回 null。用于让 Flutter 侧 Dio 走系统代理（Clash/V2Ray 等）。
     */
    private fun getSystemProxy(): String? {
        return try {
            val uri = URI("https://api.github.com")
            val proxies = ProxySelector.getDefault().select(uri)
            for (p in proxies) {
                if (p.type() == java.net.Proxy.Type.HTTP && p.address() != null) {
                    val addr = p.address()
                    if (addr is java.net.InetSocketAddress) {
                        return "${addr.hostString}:${addr.port}"
                    }
                    return addr.toString()
                }
            }
            null
        } catch (e: Exception) {
            null
        }
    }
}
