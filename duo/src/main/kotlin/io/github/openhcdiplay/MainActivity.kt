package io.github.openhcdiplay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import duo.bridge.BackendId
import duo.bridge.BackendState
import duo.bridge.BridgeRegistry
import duo.bridge.ConnectMode
import duo.bridge.UsbRouter

/**
 * OpenHCDiPlay 统一首页。
 * P0 骨架：协议卡片 + USB 分流 + 会话独占状态展示；
 * P2 在此把「连接」按钮接到 bridge 的真实会话编排上。
 */
class MainActivity : ComponentActivity() {

    private val registry = BridgeRegistry(this)

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
                @Suppress("DEPRECATION")
                val device: UsbDevice? = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                device?.let { routeDevice(it) }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 启动自检：先用纯 View 立即出首帧（赶走系统启动画面），分步显示进度；
        // 全部通过后再切 Compose 主界面。卡在哪一步、日志里都有。
        val boot = BootLog(this)
        val status = android.widget.TextView(this).apply {
            textSize = 15f
            setPadding(40, 60, 40, 40)
            text = "OpenHCDiPlay 启动自检\n\n"
        }
        setContentView(android.widget.ScrollView(this).apply { addView(status) })

        fun step(msg: String) {
            boot.log(msg)
            status.append("✓ $msg\n")
        }
        fun showError(title: String, t: Throwable) {
            boot.log("失败：$title ${t.javaClass.name}: ${t.message}")
            CrashTrap.report(t)
            startActivity(
                android.content.Intent(this, ErrorActivity::class.java)
                    .putExtra(ErrorActivity.EXTRA_MESSAGE, "$title：${t.javaClass.name}\n${t.message}\n\n${CrashTrap.trace(t)}"),
            )
            finish()
        }

        try {
            step("① 进程已启动（安卓 ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}）")
            CrashTrap.install(applicationContext)
            step("② 崩溃捕获已装")

            val filter = IntentFilter(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(usbReceiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(usbReceiver, filter)
            }
            step("③ USB 广播已注册")

            val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
            val devices = usbManager.deviceList
            step("④ USB 扫描完成：${devices.size} 台设备")
            devices.values.forEach { routeDevice(it) }
            step("⑤ USB 分流完成")

            step("⑥ 正在切换主界面……")
            status.post {
                try {
                    setContent { DuoHome() }
                    boot.log("⑦ Compose 主界面已设置")
                } catch (t: Throwable) {
                    showError("主界面渲染失败", t)
                }
            }
        } catch (t: Throwable) {
            showError("启动失败", t)
        }
    }

    /** 按 VID / iAP2 接口特征分流到对应协议链路。 */
    private fun routeDevice(device: UsbDevice) {
        val hasIap2 = (0 until device.interfaceCount).any {
            device.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC
        }
        registry.onUsbAttached(device.vendorId, hasIap2)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun DuoHome() {
        val hicarState by registry.hicar.state.collectAsState()
        val carplayState by registry.carplay.state.collectAsState()
        val usbHint by registry.usbHint.collectAsState()

        Scaffold(
            topBar = { TopAppBar(title = { Text("OpenHCDiPlay") }) },
        ) { padding ->
            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(usbHint, style = MaterialTheme.typography.bodyMedium)

                BackendCard(
                    id = BackendId.HICAR,
                    phone = BackendId.HICAR.phone,
                    state = hicarState,
                    qr = registry.hicar.qrText.collectAsState().value,
                    onConnectWired = { registry.hicar.start(ConnectMode.WIRED) },
                    onConnectWireless = { registry.hicar.start(ConnectMode.WIRELESS) },
                    onStop = { registry.hicar.stop() },
                )
                BackendCard(
                    id = BackendId.CARPLAY,
                    phone = BackendId.CARPLAY.phone,
                    state = carplayState,
                    qr = null,
                    onConnectWired = { registry.carplay.start(ConnectMode.WIRED) },
                    onConnectWireless = { registry.carplay.start(ConnectMode.WIRELESS) },
                    onStop = { registry.carplay.stop() },
                )

                Text(
                    "占用通道：" + (registry.mutex.current?.label ?: "空闲"),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun BackendCard(
    id: BackendId,
    phone: String,
    state: BackendState,
    qr: String?,
    onConnectWired: () -> Unit,
    onConnectWireless: () -> Unit,
    onStop: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(id.label, style = MaterialTheme.typography.titleMedium)
            Text("适用手机：$phone", style = MaterialTheme.typography.bodySmall)
            Text(
                when (state) {
                    is BackendState.Idle -> "空闲"
                    is BackendState.Discovering -> "发现手机中……"
                    is BackendState.Connecting -> "连接中：${state.detail}"
                    is BackendState.Projecting -> "投屏中：${state.detail}"
                    is BackendState.Error -> state.message
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (qr != null && state is BackendState.Discovering || qr != null && state is BackendState.Connecting) {
                Text(
                    "请用手机「智慧生活/HiCar」扫码（首页二维码）连接，连接码见状态行；扫码功能需在手机上打开 HiCar 扫一扫",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(qr.take(120) + if (qr.length > 120) "…" else "", style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.TextButton(onClick = onConnectWired) { Text("连接（有线）") }
                androidx.compose.material3.TextButton(onClick = onConnectWireless) { Text("连接（无线）") }
                androidx.compose.material3.TextButton(onClick = onStop) { Text("停止") }
            }
        }
    }
}
