package duo.bridge

/**
 * USB 设备分流：插上线的那一瞬，决定这次交给 HiCar 还是 CarPlay。
 *
 * 判定表（对应《合并方案》§4.2）：
 * - Apple    0x05AC + iAP2 接口          → DiPlay（CarPlay 有线）
 * - Huawei   0x12D1                      → OpenHC（HiCar 有线）
 * - Honor    0x12D1 变体（荣耀部分机型用 0x12D1 之外的 PID，VID 仍多为 0x12D1）
 * - 其余     交给出弹窗让车主手动指定。
 *
 * 误判兜底：任何识别结果都可以被车主在首页手动覆盖。
 */
object UsbRouter {

    const val VENDOR_APPLE = 0x05AC
    const val VENDOR_HUAWEI = 0x12D1

    /** 按 VID / iAP2 接口特征分类。返回 null 表示无法识别，需要车主手动选择。 */
    fun classify(vendorId: Int, hasIap2Interface: Boolean = false): BackendId? = when {
        vendorId == VENDOR_APPLE && hasIap2Interface -> BackendId.CARPLAY
        vendorId == VENDOR_APPLE -> BackendId.CARPLAY
        vendorId == VENDOR_HUAWEI -> BackendId.HICAR
        else -> null
    }

    /** 人话描述，首页直接展示。 */
    fun describe(backendId: BackendId?): String = when (backendId) {
        BackendId.HICAR -> "检测到华为 / 荣耀手机，走 HiCar 有线"
        BackendId.CARPLAY -> "检测到 iPhone，走 CarPlay 有线"
        null -> "已连接未知 USB 设备，请在首页手动选择协议"
    }
}
