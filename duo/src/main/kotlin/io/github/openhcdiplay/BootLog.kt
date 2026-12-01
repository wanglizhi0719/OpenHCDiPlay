package io.github.openhcdiplay

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 启动日志：每一步带时间戳追加写入应用外部私有目录，
 * 位置：<外部存储>/Android/data/io.github.openhcdiplay/files/boot-log.txt。
 * 车机无授权也可读写，用文件管理器即可导出。
 */
class BootLog(context: Context) {

    private val file: File? = context.getExternalFilesDir(null)?.let { File(it, "boot-log.txt") }
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.CHINA)

    fun log(msg: String) {
        val line = "${fmt.format(Date())}  $msg\n"
        runCatching { file?.appendText(line) }
    }
}
