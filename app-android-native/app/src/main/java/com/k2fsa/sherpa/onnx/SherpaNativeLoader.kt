package com.k2fsa.sherpa.onnx

import java.io.File

/**
 * sherpa-onnx 原生库加载器。
 *
 * release 包不内置 libonnxruntime.so / libsherpa-onnx-jni.so（为把 APK 控制在 ~10MB），
 * 改为首次使用语音识别时运行时下载到 filesDir/native-libs/，由本加载器从绝对路径加载。
 * debug 包仍把两个 .so 打进 jniLibs，走 System.loadLibrary 方便本地调试。
 *
 * 加载顺序很重要：jni.so 静态依赖 onnxruntime（NEEDED 表），必须先加载 onnxruntime，
 * 动态链接器才能在已加载的库集合中解析它。
 */
object SherpaNativeLoader {

    /** 运行时下载的 .so 目录；由应用启动时设置（release 场景）。
     *  null 表示使用 APK 内打包的 jniLibs（debug 场景）。 */
    @Volatile
    var nativeLibDir: File? = null

    @Volatile
    private var loaded = false

    @Synchronized
    fun load() {
        if (loaded) return
        val dir = nativeLibDir
        if (dir != null) {
            System.load(File(dir, "libonnxruntime.so").absolutePath)
            System.load(File(dir, "libsherpa-onnx-jni.so").absolutePath)
        } else {
            System.loadLibrary("sherpa-onnx-jni")
        }
        loaded = true
    }
}
