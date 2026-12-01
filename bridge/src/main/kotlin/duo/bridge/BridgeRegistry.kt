package duo.bridge

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 桥接层注册表：壳首页唯一的数据源。
 * 持有两条链路的 backend 与独占锁，并把 USB 插拔事件路由到对应 backend。
 */
class BridgeRegistry(context: Context) {

    private val appContext = context.applicationContext

    val mutex = SessionMutex()

    val hicar: HicarBackend = HicarBackend(mutex, appContext)
    val carplay: CarplayBackend = CarplayBackend(mutex, appContext)

    fun backend(id: BackendId): ProtocolBackend = when (id) {
        BackendId.HICAR -> hicar
        BackendId.CARPLAY -> carplay
    }

    private val _usbHint = MutableStateFlow("等待连接手机……")
    /** 首页顶部的一行提示（USB 分流结果）。 */
    val usbHint: MutableStateFlow<String> = _usbHint

    /**
     * USB 设备插入时调用：按 VID/iAP2 特征分流并更新首页提示。
     * vendorId 来自 UsbDevice.getVendorId()；hasIap2Interface 由调用方按接口 class 检查。
     */
    fun onUsbAttached(vendorId: Int, hasIap2Interface: Boolean): BackendId? {
        val routed = UsbRouter.classify(vendorId, hasIap2Interface)
        _usbHint.value = UsbRouter.describe(routed)
        return routed
    }
}
