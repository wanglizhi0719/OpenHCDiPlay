package duo.bridge

/**
 * 合并壳里的一条投屏链路（协议后端）。
 *
 * 设计原则（对应《合并方案》§3.3）：
 * - 上游协议栈（OpenHC core/platform、DiPlay shared）不做任何修改；
 * - 每个 backend 只在桥接层包装上游的会话编排入口；
 * - 同一时刻只允许一个 backend 占用 USB / WiFi / 音频通道（见 [SessionMutex]）。
 */
enum class BackendId(val label: String, val phone: String) {
    HICAR("OpenHC（HiCar）", "华为 / 荣耀手机"),
    CARPLAY("DiPlay（CarPlay）", "苹果 iPhone"),
}

/** 后端运行状态的统一视图，首页按它渲染卡片。 */
sealed interface BackendState {
    data object Idle : BackendState
    data object Discovering : BackendState
    data class Connecting(val detail: String) : BackendState
    data class Projecting(val detail: String) : BackendState
    data class Error(val message: String) : BackendState
}

/** 连接方式。 */
enum class ConnectMode { WIRED, WIRELESS }

/** 一条协议链路的统一入口。P2 阶段在此挂接上游真实会话编排（见 README 路线图）。 */
interface ProtocolBackend {
    val id: BackendId
    val state: kotlinx.coroutines.flow.StateFlow<BackendState>

    /**
     * 有线探测：给定 USB 设备的特征，判断是否属于本链路。
     * 判定依据见 [UsbRouter]。
     */
    fun matchesUsb(vendorId: Int, hasIap2Interface: Boolean): Boolean

    /** 发起连接。实现必须先通过 [SessionMutex.tryAcquire] 拿到独占权。 */
    fun start(mode: ConnectMode)

    /** 停止连接并释放独占权。 */
    fun stop()
}
