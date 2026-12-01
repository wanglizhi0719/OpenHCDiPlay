package duo.bridge

import io.github.gcbond.openhc.core.session.SocketRunner
import io.github.gcbond.openhc.core.session.WifiNetwork
import io.github.gcbond.openhc.core.session.WirelessAction
import io.github.gcbond.openhc.core.session.WirelessChannel
import io.github.gcbond.openhc.core.session.WirelessEvent
import io.github.gcbond.openhc.core.session.WirelessOutput
import io.github.gcbond.openhc.core.session.WirelessRunnerBridge
import io.github.gcbond.openhc.core.nearby.WifiMode
import io.github.gcbond.openhc.platform.bluetooth.RfcommClient
import io.github.gcbond.openhc.platform.bluetooth.RfcommEndpoint
import io.github.gcbond.openhc.platform.bluetooth.RfcommEvents
import io.github.gcbond.openhc.platform.wifi.DirectGroup
import io.github.gcbond.openhc.platform.wifi.DirectGroupEvents
import io.github.gcbond.openhc.platform.wifi.DirectMacSource
import io.github.gcbond.openhc.platform.wifi.HotspotMacSource
import io.github.gcbond.openhc.platform.wifi.LocalHotspot
import io.github.gcbond.openhc.platform.wifi.LocalHotspotEvents
import io.github.gcbond.openhc.platform.wifi.LocalHotspotHandle
import io.github.gcbond.openhc.platform.wifi.MacText
import java.util.UUID

/**
 * HiCar 无线会话的平台动作执行器（从 OpenHC app 层的 WirelessPlatformExecutor 移植进桥接层，
 * 上游改为公开可见性，逻辑保持一致——后续跟上游更新时按 patches 同步即可）。
 *
 * [WirelessRunnerBridge] 交出的蓝牙、WiFi 动作在这里接到平台层（RFCOMM 监听、本地热点/直连组），
 * 结果按会话给的 id 经 [DuoResults] 交回；无线事件转给 [onEvent]。
 */
class DuoWirelessResults : DuoResults {
    lateinit var runner: SocketRunner
    lateinit var bridge: WirelessRunnerBridge

    override fun onListening(id: Int, port: Int) = runner.submit { now -> bridge.onListening(id, port, now) }

    override fun onAccepted(id: Int, remote: String) = runner.submit { now -> bridge.onAccepted(id, remote, now) }

    override fun onConnected(id: Int) = runner.submit { now -> bridge.onConnected(id, now) }

    override fun onData(id: Int, data: ByteArray) = runner.submit { now -> bridge.onData(id, data, 0, data.size, now) }

    override fun onClosed(id: Int) = runner.submit { now -> bridge.onClosed(id, now) }

    override fun onIoError(id: Int, message: String) = runner.submit { now -> bridge.onIoError(id, message, now) }

    override fun onWifiNetworkReady(id: Int, network: WifiNetwork) =
        runner.submit { now -> bridge.onWifiNetworkReady(id, network, now) }
}

interface DuoResults {
    fun onListening(id: Int, port: Int)
    fun onAccepted(id: Int, remote: String)
    fun onConnected(id: Int)
    fun onData(id: Int, data: ByteArray)
    fun onClosed(id: Int)
    fun onIoError(id: Int, message: String)
    fun onWifiNetworkReady(id: Int, network: WifiNetwork)
}

class DuoWirelessExecutor(
    private val openRfcomm: (serviceName: String, uuid: UUID, events: RfcommEvents) -> RfcommEndpoint,
    /** 车机主动连手机（车机主动回连）：[channel] 不为 null 时先按通道号直连，否则按 [uuid] 查 SDP。 */
    private val dialRfcomm: (address: String, uuid: UUID, channel: Int?, events: RfcommClient.Events) -> RfcommEndpoint,
    private val startHotspot: (LocalHotspotEvents) -> LocalHotspotHandle,
    /** 不为 null 时会话要的网络改建 WiFi 直连组（设置里「无线方式」选了直连）。 */
    private val startDirect: ((DirectGroupEvents) -> LocalHotspotHandle)? = null,
    private val results: DuoResults,
    private val onEvent: (WirelessEvent) -> Unit,
    private val log: (String) -> Unit,
) {
    private val lock = Any()
    private val listeners = HashMap<Int, RfcommEndpoint>()
    private val connections = HashMap<Int, RfcommEndpoint>()
    private val hotspots = HashMap<Int, LocalHotspotHandle>()
    private var closed = false

    @Volatile
    private var readyHotspot: LocalHotspot? = null

    @Volatile
    private var readyDirect: DirectGroup? = null

    fun execute(output: WirelessOutput) {
        when (output) {
            is WirelessAction.ListenRfcomm -> listen(output)
            is WirelessAction.ConnectRfcomm -> dial(output)
            is WirelessAction.RfcommWrite -> write(output)
            is WirelessAction.RfcommClose -> closeRfcomm(output.id)
            is WirelessAction.StartWifiNetwork -> {
                val direct = startDirect
                if (direct != null) startDirectGroup(output.id, direct) else startLocalHotspot(output.id)
            }
            is WirelessAction.StopWifiNetwork -> stopHotspot(output.id)
            is WirelessEvent -> {
                if (output is WirelessEvent.ConnectionInfoSent && output.channel == null) {
                    val group = readyDirect
                    log(
                        "连接串已发给手机（端口 ${output.port}，直连格式），等手机加入直连组（以手机连上 TCP 端口为准）" +
                            "（手机报的 MAC ${MacText.mask(output.phoneMac)}；组在 ${group?.frequencyMhz ?: "?"} MHz，${group?.frequencySource ?: "来源未知"}）",
                    )
                } else if (output is WirelessEvent.ConnectionInfoSent) {
                    log(
                        "连接串已发给手机（端口 ${output.port}），等手机连上车机热点（以手机连上 TCP 端口为准，热点看不到终端列表）" +
                            "（手机报的 MAC ${MacText.mask(output.phoneMac)}）",
                    )
                    val hotspot = readyHotspot
                    log(
                        "连接串端口后一段填信道号 ${output.channel}：按报给手机的频率 ${hotspot?.frequencyMhz ?: "?"} MHz 换算，" +
                            "频率来源：${hotspot?.frequencySource?.label ?: "未知"}",
                    )
                }
                onEvent(output)
            }
            is WirelessOutput.Common -> log("平台回调收到了 TCP 输出，忽略：$output")
        }
    }

    /** 关掉还开着的全部监听、连接和热点（会话没能按顺序收尾时兜底）。之后再来的动作一律不执行。 */
    fun closeAll() {
        val endpoints: List<RfcommEndpoint>
        val handles: List<LocalHotspotHandle>
        synchronized(lock) {
            closed = true
            endpoints = (listeners.values + connections.values).distinct()
            handles = hotspots.values.toList()
            listeners.clear()
            connections.clear()
            hotspots.clear()
        }
        if (endpoints.isNotEmpty() || handles.isNotEmpty()) log("兜底关闭：${endpoints.size} 个蓝牙监听或连接、${handles.size} 个热点")
        for (e in endpoints) {
            e.closeListener()
            e.closeConnection()
        }
        for (h in handles) h.stop()
    }

    // ---------------------------------------------------------------- 蓝牙

    private fun listen(action: WirelessAction.ListenRfcomm) {
        val label = action.channel.label
        val events = object : RfcommEvents {
            override fun onListening(channel: Int) = ifListening(action.id) {
                val port = if (channel in RFCOMM_CHANNELS) channel else 0
                log("$label：监听已开（UUID ${action.uuid}，通道号 ${if (port == 0) "读不到" else port}）")
                if (port == 0 && action.needChannelNumber) log("$label：拿不到通道号，手机连不上这个子通道，会话会结束")
                results.onListening(action.id, port)
            }

            override fun onListenFailed(message: String) = ifListening(action.id) {
                log("$label：$message")
                results.onIoError(action.id, message)
            }

            override fun onAccepted(remoteAddress: String) = ifConnected(action.acceptId) {
                log("$label：手机连上了（${MacText.mask(remoteAddress)}）")
                results.onAccepted(action.acceptId, remoteAddress)
            }

            override fun onData(data: ByteArray) = ifConnected(action.acceptId) { results.onData(action.acceptId, data) }

            override fun onClosed() = ifConnected(action.acceptId) {
                log("$label：手机关闭了连接")
                results.onClosed(action.acceptId)
            }

            override fun onConnectionError(message: String) = ifConnected(action.acceptId) {
                log("$label：$message")
                results.onIoError(action.acceptId, message)
            }
        }
        val name = if (action.channel == WirelessChannel.BLUETOOTH_CONTROL) CONTROL_SERVICE_NAME else AUTH_SERVICE_NAME
        val endpoint = openRfcomm(name, action.uuid, events)
        synchronized(lock) {
            if (!closed) {
                listeners[action.id] = endpoint
                connections[action.acceptId] = endpoint
            }
        }
        if (isClosed()) {
            endpoint.closeListener()
            endpoint.closeConnection()
            return
        }
        endpoint.start()
    }

    private fun dial(action: WirelessAction.ConnectRfcomm) {
        val label = action.channel.label
        val how = action.rfcommChannel?.let { "通道 $it" } ?: "按 SDP 查 ${action.uuid}"
        log("$label：车机去连手机（${MacText.mask(action.address)}，$how）")
        val events = object : RfcommClient.Events {
            override fun onConnected() = ifConnected(action.id) {
                log("$label：连上手机了")
                results.onConnected(action.id)
            }

            override fun onConnectFailed(message: String) = ifConnected(action.id) {
                log("$label：$message")
                results.onIoError(action.id, message)
            }

            override fun onData(data: ByteArray) = ifConnected(action.id) { results.onData(action.id, data) }

            override fun onClosed() = ifConnected(action.id) {
                log("$label：手机关闭了连接")
                results.onClosed(action.id)
            }

            override fun onConnectionError(message: String) = ifConnected(action.id) {
                log("$label：$message")
                results.onIoError(action.id, message)
            }

            override fun onNote(message: String) = ifConnected(action.id) { log("$label：$message") }
        }
        val endpoint = dialRfcomm(action.address, action.uuid, action.rfcommChannel, events)
        synchronized(lock) {
            if (!closed) connections[action.id] = endpoint
        }
        if (isClosed()) {
            endpoint.closeConnection()
            return
        }
        endpoint.start()
    }

    private fun write(action: WirelessAction.RfcommWrite) {
        val endpoint = synchronized(lock) { connections[action.id] }
        if (endpoint == null) {
            log("写到已经关闭或不存在的蓝牙连接 ${action.id}，丢弃 ${action.bytes.size} 字节")
            return
        }
        endpoint.write(action.bytes.copyOf())
    }

    private fun closeRfcomm(id: Int) {
        val listener: RfcommEndpoint?
        val connection: RfcommEndpoint?
        synchronized(lock) {
            listener = listeners.remove(id)
            connection = connections.remove(id)
        }
        listener?.closeListener()
        connection?.closeConnection()
    }

    // ---------------------------------------------------------------- WiFi

    private fun startLocalHotspot(id: Int) {
        val events = object : LocalHotspotEvents {
            override fun onReady(hotspot: LocalHotspot) = ifHotspot(id) {
                if (!hotspot.frequencySource.verified) {
                    log("热点的频率是推测值（${hotspot.frequencySource.label}）：手机找不到网时先查这个")
                }
                if (hotspot.bssidSource == HotspotMacSource.PLACEHOLDER) log("读不到热点网卡的真实 MAC，连接串里的 BSSID 用占位值")
                readyHotspot = hotspot
                results.onWifiNetworkReady(
                    id,
                    WifiNetwork(hotspot.localIp, hotspot.networkName, hotspot.bssid, hotspot.passphrase, hotspot.frequencyMhz),
                )
            }

            override fun onFailed(message: String) = ifHotspot(id) { results.onIoError(id, message) }

            override fun onLost(message: String) = ifHotspot(id) {
                log(message)
                results.onClosed(id)
            }
        }
        val handle = startHotspot(events)
        synchronized(lock) { if (!closed) hotspots[id] = handle }
        if (isClosed()) return handle.stop()
        log("开始开热点（手机已经认证通过）")
        handle.start()
    }

    private fun stopHotspot(id: Int) {
        val handle = synchronized(lock) { hotspots.remove(id) } ?: return
        log(if (startDirect != null) "拆掉直连组" else "关掉热点")
        handle.stop()
    }

    private fun startDirectGroup(id: Int, factory: (DirectGroupEvents) -> LocalHotspotHandle) {
        val events = object : DirectGroupEvents {
            override fun onReady(group: DirectGroup) = ifHotspot(id) {
                if (group.macSource == DirectMacSource.PLACEHOLDER) log("读不到直连网卡的真实 MAC，连接串里的组主 MAC 用占位值")
                readyDirect = group
                results.onWifiNetworkReady(
                    id,
                    WifiNetwork(group.localIp, group.networkName, group.ownerMac, group.passphrase, group.frequencyMhz, WifiMode.DIRECT),
                )
            }

            override fun onFailed(message: String) = ifHotspot(id) { results.onIoError(id, message) }

            override fun onLost(message: String) = ifHotspot(id) {
                log(message)
                results.onClosed(id)
            }
        }
        val handle = factory(events)
        synchronized(lock) { if (!closed) hotspots[id] = handle }
        if (isClosed()) return handle.stop()
        log("开始建直连组（手机已经认证通过）")
        handle.start()
    }

    // ---------------------------------------------------------------- 工具

    private inline fun ifListening(id: Int, block: () -> Unit) {
        if (synchronized(lock) { listeners.containsKey(id) }) block()
    }

    private inline fun ifConnected(id: Int, block: () -> Unit) {
        if (synchronized(lock) { connections.containsKey(id) }) block()
    }

    private inline fun ifHotspot(id: Int, block: () -> Unit) {
        if (synchronized(lock) { hotspots.containsKey(id) }) block()
    }

    private fun isClosed() = synchronized(lock) { closed }

    companion object {
        /** SDP 里登记的服务名，手机不看名字。 */
        const val CONTROL_SERVICE_NAME = "OpenHC"
        const val AUTH_SERVICE_NAME = "OpenHC-Auth"

        private val RFCOMM_CHANNELS = 1..30
    }
}
