package io.github.openhcdiplay

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * 崩溃捕获器：任何未捕获异常先写进应用私有外部目录，再交回系统默认处理。
 * 文件位置：<外部存储>/Android/data/io.github.openhcdiplay/files/last-crash.txt，
 * 车机上无授权也可读写（getExternalFilesDir 不需要存储权限）。
 */
object CrashTrap {

    /** 闪退现场的堆栈文本（给 [ErrorActivity] 展示）。 */
    @Volatile
    var lastTrace: String? = null
        private set

    /** 记录一次被 try/catch 接住的异常（堆栈同时存到内存与文件）。 */
    fun report(t: Throwable) {
        lastTrace = trace(t)
        runCatching { save(appContextRef ?: return, lastTrace ?: "") }
    }

    private var appContextRef: Context? = null

    fun install(appContext: Context) {
        appContextRef = appContext.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            lastTrace = trace(throwable)
            runCatching { save(appContextRef ?: return@setDefaultUncaughtExceptionHandler, lastTrace ?: "") }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** 把任意 Throwable 转成完整堆栈文本。 */
    fun trace(t: Throwable): String = StringWriter().also { t.printStackTrace(PrintWriter(it)) }.toString()

    private fun save(context: Context, text: String) {
        val dir = context.getExternalFilesDir(null) ?: return
        File(dir, "last-crash.txt").writeText(
            buildString {
                appendLine("time: ${System.currentTimeMillis()}")
                appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}  android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                appendLine()
                append(text)
            },
        )
    }
}
