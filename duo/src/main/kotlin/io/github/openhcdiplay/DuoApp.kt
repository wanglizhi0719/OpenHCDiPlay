package io.github.openhcdiplay

import android.app.Application
import android.content.Context

/**
 * 进程级崩溃捕获：attachBaseContext 是应用代码最早能执行的时机，
 * 在这里装好捕获器，Application/Provider 初始化阶段的崩溃也能留痕。
 */
class DuoApp : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        CrashTrap.install(this)
    }
}
