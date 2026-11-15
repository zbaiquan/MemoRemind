package com.k2fsa.sherpa.onnx

import android.os.Build
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * sherpa-onnx 原生库加载器。
 *
 * release 包不内置 libonnxruntime.so / libsherpa-onnx-jni.so（为把 APK 控制在 ~10MB），
 * 改为首次使用语音识别时运行时下载到 filesDir/native-libs/，由本加载器从绝对路径加载。
 * debug 包仍把两个 .so 打进 jniLibs，走 System.loadLibrary 方便本地调试。
 *
 * 加载顺序很重要：jni.so 静态依赖 onnxruntime（NEEDED 表），必须先加载 onnxruntime，
 * 动态链接器才能在已加载的库集合中解析它。
 *
 * 加载失败一律转成 [lastError] + false，绝不抛出异常：调用方必须先用返回值判断，
 * 未成功前不得触碰 OnlineRecognizer / OnlineStream 类（否则类初始化失败会抛 Error，
 * 且该类会被永久标记为初始化失败，只能重启进程恢复）。
 */
object SherpaNativeLoader {

    private const val TAG = "SherpaNative"
    private const val LIB_ONNXRUNTIME = "libonnxruntime.so"
    private const val LIB_SHERPA_JNI = "libsherpa-onnx-jni.so"

    /** 运行时下载的 .so 目录；由应用启动时设置（release 场景）。
     *  null 表示使用 APK 内打包的 jniLibs（debug 场景）。 */
    @Volatile
    var nativeLibDir: File? = null

    @Volatile
    private var loaded = false

    /** 最近一次加载失败原因（用于界面提示）；成功或未尝试时为 null */
    @Volatile
    var lastError: String? = null
        private set

    @Synchronized
    fun load(): Boolean {
        if (loaded) return true
        lastError = null
        // 本项目只分发 arm64-v8a 推理库（APK abiFilters 同样只保留 arm64）。
        // x86_64 模拟器上 dlopen 必然失败，提前给出可操作的提示，避免被误判为下载失败或闪退。
        val abis = Build.SUPPORTED_ABIS.toList()
        if (abis.none { it.startsWith("arm64") }) {
            lastError = "当前设备架构为 ${abis.firstOrNull() ?: "未知"}，语音库仅支持 arm64；请改用 arm64 模拟器/真机，或切换系统识别引擎"
            Log.e(TAG, "[ASR] $lastError")
            return false
        }
        return try {
            val dir = nativeLibDir
            if (dir == null) {
                System.loadLibrary("sherpa-onnx-jni")
            } else {
                val onnx = File(dir, LIB_ONNXRUNTIME)
                val jni = File(dir, LIB_SHERPA_JNI)
                val invalid = listOf(onnx, jni).firstOrNull { !isValidNativeLibrary(it) }
                if (invalid != null) {
                    val msg = "原生库缺失或损坏：${invalid.name}"
                    lastError = msg
                    Log.e(TAG, msg)
                    return false
                }
                // Android 17+ 禁止 dlopen 可写的 .so（targetSdk 37 起强制），加载前统一置只读。
                listOf(onnx, jni).forEach {
                    if (!it.setReadOnly()) Log.w(TAG, "置只读失败: ${it.name}")
                }
                System.load(onnx.absolutePath)
                System.load(jni.absolutePath)
            }
            loaded = true
            true
        } catch (e: Throwable) {
            lastError = "原生库加载失败：${e.message ?: e.javaClass.simpleName}"
            Log.e(TAG, lastError, e)
            false
        }
    }

    /** 原生库是否具备可加载的基本条件：存在、非空、可读且 ELF 魔数正确 */
    fun isValidNativeLibrary(file: File): Boolean {
        if (!file.isFile || file.length() == 0L || !file.canRead()) return false
        return try {
            file.inputStream().use { input ->
                val head = ByteArray(4)
                input.read(head) == 4 &&
                    head[0] == 0x7F.toByte() &&
                    head[1] == 'E'.code.toByte() &&
                    head[2] == 'L'.code.toByte() &&
                    head[3] == 'F'.code.toByte()
            }
        } catch (e: IOException) {
            Log.w(TAG, "无法读取原生库头部: ${file.name}", e)
            false
        }
    }
}
