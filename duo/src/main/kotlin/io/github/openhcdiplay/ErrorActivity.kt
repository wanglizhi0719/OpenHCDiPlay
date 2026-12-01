package io.github.openhcdiplay

import android.app.Activity
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView

/**
 * 诊断页：主界面崩溃时用它兜底显示错误内容（纯 View，不依赖 Compose，
 * 保证「即使 Compose 初始化有问题也能显示」）。
 */
class ErrorActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val message = intent.getStringExtra(EXTRA_MESSAGE) ?: CrashTrap.lastTrace ?: "无捕获到的异常，但主界面没有启动"
        val tv = TextView(this).apply {
            text = message
            textSize = 13f
            setPadding(32, 32, 32, 32)
            setTextIsSelectable(true)
        }
        setContentView(ScrollView(this).apply { addView(tv) })
        title = "OpenHCDiPlay 诊断"
    }

    companion object {
        const val EXTRA_MESSAGE = "message"
    }
}
