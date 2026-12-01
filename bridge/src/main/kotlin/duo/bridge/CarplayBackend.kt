package duo.bridge

import com.shilapi.xcertplay.orchestration.CarPlayController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * DiPlay（CarPlay）链路的桥接包装。
 *
 * P2 接入点（《合并方案》§6 / P1-P2 阶段）：
 * - 有线：vendor/diplay/shared 的 [CarPlayController]（iAP2 + AirPlay 全栈编排，`start()` 即拉起）；
 * - 无线：同一 Controller 的 WiFi Direct / 车机热点路径（shared/network + jmdns 发现）。
 * 上游编排依赖 common 模块的设置存储（com.shilapi.xcertplay.settings），
 * 桥接层在 P2 阶段把设置注入改为统一存储的命名空间视图。
 */
class CarplayBackend(
    private val mutex: SessionMutex,
    private val appContext: android.content.Context,
) : ProtocolBackend {

    private val _state = MutableStateFlow<BackendState>(BackendState.Idle)
    override val state: StateFlow<BackendState> = _state

    override val id: BackendId = BackendId.CARPLAY

    override fun matchesUsb(vendorId: Int, hasIap2Interface: Boolean): Boolean =
        UsbRouter.classify(vendorId, hasIap2Interface) == BackendId.CARPLAY

    /**
     * P2 在此构造 [CarPlayController] 并调用 `start()`；
     * 有线 iPhone 的识别特征（Apple VID 0x05AC + iAP2 接口）见 [UsbRouter]。
     */
    override fun start(mode: ConnectMode) {
        if (!mutex.tryAcquire(id)) {
            _state.value = BackendState.Error("另一条链路正在投屏，请先停止")
            return
        }
        // P2: CarPlayController(context, ...).start()
        _state.value = BackendState.Error("CarPlay 会话编排接入中（P2 阶段），当前为骨架版")
        mutex.release(id)
    }

    override fun stop() {
        mutex.release(id)
        _state.value = BackendState.Idle
    }
}
