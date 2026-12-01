package duo.bridge

import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.util.Log
import io.github.gcbond.openhc.connection.BluetoothAddressPolicy
import io.github.gcbond.openhc.connection.DeviceInfo
import io.github.gcbond.openhc.core.hisight.AccessUnit
import io.github.gcbond.openhc.core.hisight.AccessUnitSink
import io.github.gcbond.openhc.core.session.DisplaySettings
import io.github.gcbond.openhc.core.session.SessionEvent
import io.github.gcbond.openhc.core.session.SocketRunner
import io.github.gcbond.openhc.core.session.WirelessEvent
import io.github.gcbond.openhc.core.session.WirelessReceiverSession
import io.github.gcbond.openhc.core.session.WirelessRunnerBridge
import io.github.gcbond.openhc.core.session.WirelessReceiverConfig
import io.github.gcbond.openhc.core.session.WirelessTimeouts
import io.github.gcbond.openhc.platform.bluetooth.RfcommClient
import io.github.gcbond.openhc.platform.bluetooth.RfcommServer
import io.github.gcbond.openhc.platform.media.VideoDecoder
import io.github.gcbond.openhc.platform.usb.UsbDescriber
import io.github.gcbond.openhc.platform.wifi.LocalHotspotOwner
import io.github.gcbond.openhc.trust.FileTrustStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicReference

/**
 * OpenHC（HiCar）链路的桥接包装。P2 无线接线（2026-12）：
 *
 * - 有线：仍是占位，接缝在 [UsbDescriber.phoneMode] + platform/usb/WiredSession；
 * - **无线已接通编译级链路**：[io.github.gcbond.openhc.IdentityLoader]（身份资产）→ [FileTrustStore]（配对存储）→
 *   [WirelessReceiverSession]（协议编排，内部自带 ProductionWirelessLayers）→
 *   [WirelessRunnerBridge] + [SocketRunner]（协议线程泵）→ [DuoWirelessExecutor]
 *   （RFCOMM 监听/拨号、本地热点；车机自带热点/直连组在 P3 按设置接入）→ [VideoDecoder]（视频汇）。
 *   与上游 app 层 WirelessController 的差异仅在于：设置取 duo 统一壳的默认值、
 *   音频暂不声明（P3 接 AudioOutput）、二维码经 [qrText] 交给统一首页渲染。
 */
class HicarBackend(
    private val mutex: SessionMutex,
    private val appContext: Context,
) : ProtocolBackend {

    private val _state = MutableStateFlow<BackendState>(BackendState.Idle)
    override val state: StateFlow<BackendState> = _state

    /** PairingReady 事件给出的扫码内容，统一首页据此画二维码；null 表示没有进行中的等待。 */
    val qrText = MutableStateFlow<String?>(null)

    /** 视频解码器：VideoStarted 时创建；壳层拿到 Surface 后调 [VideoDecoder.setSurface]。 */
    val decoder = MutableStateFlow<VideoDecoder?>(null)

    override val id: BackendId = BackendId.HICAR

    private val runner = AtomicReference<SocketRunner?>()
    private val executorRef = AtomicReference<DuoWirelessExecutor?>()

    override fun matchesUsb(vendorId: Int, hasIap2Interface: Boolean): Boolean =
        UsbRouter.classify(vendorId, hasIap2Interface) == BackendId.HICAR

    override fun start(mode: ConnectMode) {
        if (!mutex.tryAcquire(id)) {
            _state.value = BackendState.Error("另一条链路正在投屏，请先停止")
            return
        }
        when (mode) {
            ConnectMode.WIRED -> startWired()
            ConnectMode.WIRELESS -> startWireless()
        }
    }

    private fun startWired() {
        // P1 有线接缝：ReceiverConfig + platform/usb/WiredSession（与上游 ConnectionController 同构）。
        _state.value = BackendState.Error("HiCar 有线会话编排接入中（P1 阶段）；无线已接通，可用无线方式连接")
        mutex.release(id)
    }

    private fun startWireless() {
        val identity = when (val loaded = io.github.gcbond.openhc.IdentityLoader.load(appContext)) {
            is io.github.gcbond.openhc.IdentityLoader.Result.Loaded -> loaded.assets
            io.github.gcbond.openhc.IdentityLoader.Result.Missing -> {
                _state.value = BackendState.Error("安装包缺少 openhc-identity.json：构建时设置 OPENHC_IDENTITY_DIR 打入身份参数")
                mutex.release(id)
                return
            }
            is io.github.gcbond.openhc.IdentityLoader.Result.Invalid -> {
                _state.value = BackendState.Error("openhc-identity.json 不能用：${loaded.reason}")
                mutex.release(id)
                return
            }
        }
        val address = BluetoothAddressPolicy.chooseForWireless(DeviceInfo.systemBluetoothAddress(), null).address
        if (address == null) {
            _state.value = BackendState.Error("读不到车机蓝牙真实地址：请确认车机蓝牙已开启，或在设置里手填")
            mutex.release(id)
            return
        }
        val dm = appContext.resources.displayMetrics
        val display = try {
            DisplaySettings(
                width = Math.max(dm.widthPixels, dm.heightPixels),
                height = Math.min(dm.widthPixels, dm.heightPixels),
                fps = 30,
                dpi = dm.densityDpi,
                density = dm.density.toDouble(),
            )
        } catch (e: IllegalArgumentException) {
            _state.value = BackendState.Error("屏幕参数不对：${e.message}")
            mutex.release(id)
            return
        }
        val trustStore = try {
            FileTrustStore.open(java.io.File(appContext.filesDir, "openhcdiplay-trust"))
        } catch (e: Exception) {
            _state.value = BackendState.Error("配对存储打不开：${e.message ?: e.javaClass.simpleName}")
            mutex.release(id)
            return
        }
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null || !adapter.isEnabled) {
            _state.value = BackendState.Error("蓝牙不可用：无线连接依赖车机蓝牙")
            mutex.release(id)
            return
        }
        val config = try {
            WirelessReceiverConfig(
                identity = identity,
                bluetoothAddress = address,
                display = display,
                trustStore = trustStore,
                supportsUsb = true,
                touchInput = true,
                mediaKeyInput = false,
                timeouts = WirelessTimeouts(),
                audio = null,
            )
        } catch (e: IllegalArgumentException) {
            _state.value = BackendState.Error("无线配置不合法：${e.message}")
            mutex.release(id)
            return
        }

        val results = DuoWirelessResults()
        val executor = DuoWirelessExecutor(
            openRfcomm = { name, uuid, events -> RfcommServer(adapter, name, uuid, events, "OpenHCDiPlay-Rfcomm") },
            dialRfcomm = { addr, uuid, channel, events ->
                RfcommClient(adapter, addr, uuid, events, "OpenHCDiPlay-Wireless-dial", channel)
            },
            startHotspot = { events -> LocalHotspotOwner.get(appContext).create(events) { log -> Log.i(TAG, "热点：$log") } },
            startDirect = null, // 直连组（设置里选直连）在 P3 接入，默认热点模式
            results = results,
            onEvent = { event -> onWirelessEvent(event) },
            log = { Log.i(TAG, it) },
        )
        executorRef.set(executor)

        val session = WirelessReceiverSession(config, ForwardingDecoderSink(decoder))
        val bridge = WirelessRunnerBridge(session) { output -> executor.execute(output) }
        results.bridge = bridge
        val sessionRunner = SocketRunner(bridge, { event -> onProtocolEvent(event) })
        results.runner = sessionRunner
        bridge.attach(sessionRunner)
        runner.set(sessionRunner)
        sessionRunner.start()
        _state.value = BackendState.Discovering
    }

    private fun onWirelessEvent(event: WirelessEvent) {
        if (event is WirelessEvent.PairingReady) {
            qrText.value = event.qrCode
            _state.value = BackendState.Connecting("等手机扫码或回连（蓝牙 $event.pinCode 码）")
        }
    }

    private fun onProtocolEvent(event: SessionEvent) {
        when (event) {
            is SessionEvent.VideoStarted -> {
                if (decoder.value == null) { decoder.value = VideoDecoder() }
                _state.value = BackendState.Connecting("视频开始，等 Surface")
            }
            is SessionEvent.ProjectionRequested -> _state.value = BackendState.Projecting("HiCar 投屏中")
            is SessionEvent.Ended -> stop()
            else -> Unit
        }
    }

    override fun stop() {
        runner.getAndSet(null)?.let { r ->
            try {
                r.close()
            } catch (e: Exception) {
                Log.w(TAG, "会话收尾异常", e)
            }
        }
        executorRef.getAndSet(null)?.closeAll()
        val oldDecoder = decoder.value
        oldDecoder?.let { d ->
            try {
                d.close()
            } catch (_: Exception) {
            }
        }
        qrText.value = null
        _state.value = BackendState.Idle
        mutex.release(id)
    }

    /** 视频访问单元转发汇：解码器建好后把帧交给它（对应上游 ForwardingSink）。 */
    private class ForwardingDecoderSink(private val decoderFlow: MutableStateFlow<VideoDecoder?>) : AccessUnitSink {
        override fun onAccessUnit(unit: AccessUnit) {
            decoderFlow.value?.onAccessUnit(unit)
        }
    }

    companion object {
        private const val TAG = "OpenHCDiPlay-HiCar"
    }
}
