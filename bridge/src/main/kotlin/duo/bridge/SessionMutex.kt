package duo.bridge

import java.util.concurrent.atomic.AtomicReference

/**
 * 会话独占锁：同一时刻只允许一条链路占用 USB / WiFi / 音频通道。
 * 两个上游的应用各自都假设「自己是车里唯一的投射应用」（DiPlay 官方说明明确写了这一点），
 * 合并后由这一层统一仲裁。
 */
class SessionMutex {

    private val active = AtomicReference<BackendId?>(null)

    /** 当前占用的链路；null 表示空闲。 */
    val current: BackendId?
        get() = active.get()

    /** 尝试为 [id] 拿到独占权；已被其他链路占用时返回 false。 */
    fun tryAcquire(id: BackendId): Boolean = active.compareAndSet(null, id)

    /** 释放占用（只允许持有者自己释放）。 */
    fun release(id: BackendId) {
        active.compareAndSet(id, null)
    }
}
