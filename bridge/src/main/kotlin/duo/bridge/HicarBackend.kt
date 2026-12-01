package duo.bridge

import io.github.gcbond.openhc.core.session.ReceiverConfig
import io.github.gcbond.openhc.platform.usb.UsbDescriber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * OpenHC（HiCar）链路的桥接包装。
 *
 * P2 接入点（《合并方案》§6 / P1-P2 阶段）：
 * - 有线：vendor/openhc/app/connection/ConnectionController.kt 的编排逻辑 + platform/usb/WiredSession
 *   （ReceiverSession 为 internal 构造，经 platform 的 USB NCM 通道驱动）；
 * - 无线：vendor/openhc/app/wireless/WirelessController.kt + core/session/WirelessReceiverSession。
 * 本桥接层把上游的「身份资产 / 蓝牙地址 / 音频设置」等配置收进统一的设置存储后即可拉起。
 */
class HicarBackend(private val mutex: SessionMutex) : ProtocolBackend {

    private val _state = MutableStateFlow<BackendState>(BackendState.Idle)
    override val state: StateFlow<BackendState> = _state

    override val id: BackendId = BackendId.HICAR

    override fun matchesUsb(vendorId: Int, hasIap2Interface: Boolean): Boolean =
        UsbRouter.classify(vendorId, hasIap2Interface) == BackendId.HICAR

    /**
     * 有线探测的直接对接点：上游 [UsbDescriber.phoneMode] 会读华为手机的 USB 模式，
     * 返回值连同 [ReceiverConfig] 所需的身份资产一起构成有线会话的启动条件。
     * P2 在此调用 platform 的 WiredSession 拉起完整会话。
     */
    override fun start(mode: ConnectMode) {
        if (!mutex.tryAcquire(id)) {
            _state.value = BackendState.Error("另一条链路正在投屏，请先停止")
            return
        }
        // P2: 有线 → platform/usb/WiredSession；无线 → core/session/WirelessReceiverSession
        _state.value = BackendState.Error("HiCar 会话编排接入中（P2 阶段），当前为骨架版")
        mutex.release(id)
    }

    override fun stop() {
        mutex.release(id)
        _state.value = BackendState.Idle
    }
}
