package org.iphonerestore

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.Role
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private fun startDownload() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        vm.startDownload()?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION ->
                    vm.onPermissionResult(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
                UsbManager.ACTION_USB_DEVICE_DETACHED -> vm.onDetached(intent.usbDevice())
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                MainScreen(vm, onCopyLog = ::copyLog, onDownload = ::startDownload)
            }
        }
        if (savedInstanceState == null) vm.scan()
    }

    /** Called when an iPhone in DFU/recovery is plugged in while the app is open. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            vm.log("USB attach event")
            vm.scan()
        }
    }

    override fun onDestroy() {
        unregisterReceiver(usbReceiver)
        super.onDestroy()
    }

    private fun copyLog() {
        val cm = getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("iPhone Restore log", vm.logText()))
        Toast.makeText(this, "Log copied", Toast.LENGTH_SHORT).show()
    }
}

private fun Intent.usbDevice(): UsbDevice? =
    if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
    else @Suppress("DEPRECATION") getParcelableExtra(UsbManager.EXTRA_DEVICE)

@Composable
private fun MainScreen(vm: MainViewModel, onCopyLog: () -> Unit, onDownload: () -> Unit) {
    val s = vm.state
    val dl by vm.download.collectAsState()
    var confirmBoot by remember { mutableStateOf(false) }

    Scaffold { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.widthIn(max = 720.dp)) {
                Text("iPhone Restore", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Phase 2 preview · libusb ${vm.libusbVersion}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (s.busy) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.size(10.dp))
                        }
                        Text(s.status, style = MaterialTheme.typography.titleLarge)
                    }
                    if (s.detail.isNotEmpty()) Text(s.detail, style = MaterialTheme.typography.bodyMedium)
                }
            }

            s.identity?.let { id ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Device", style = MaterialTheme.typography.titleMedium)
                        Field("Model", s.model?.let { "${it.name} (${it.identifier})" }
                            ?: id.chipFamily?.let { "One of: $it" } ?: "Unknown")
                        Field("Mode", id.mode.label)
                        id.chipName?.let { Field("Chip", it) }
                        id.cpid?.let { Field("Chip ID", "%04X".format(it)) }
                        id.bdid?.let { Field("Board ID", "%02X".format(it) + (s.model?.let { m -> " (${m.boardConfig})" } ?: "")) }
                        id.ecid?.let { Field("ECID", it) }
                    }
                }
            }

            if (s.firmwares.isNotEmpty()) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("iOS versions Apple will install", style = MaterialTheme.typography.titleMedium)
                        s.firmwares.forEachIndexed { i, fw ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .selectable(selected = i == s.selected, enabled = dl !is DownloadStatus.Running,
                                        role = Role.RadioButton) { vm.select(i) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = i == s.selected, onClick = null)
                                Spacer(Modifier.size(8.dp))
                                Text("iOS ${fw.version}", fontWeight = FontWeight.Medium)
                                Spacer(Modifier.size(8.dp))
                                Text("build ${fw.buildId} · %.1f GB".format(fw.sizeBytes / 1e9),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        Spacer(Modifier.size(8.dp))
                        OutlinedButton(onClick = vm::checkSigning, enabled = !s.busy && s.identity?.ecid != null) {
                            Text("Check with Apple")
                        }
                        s.signing?.let { sc ->
                            Text(
                                (when (sc.ok) { true -> "✓ "; false -> "✗ "; null -> "" }) + sc.text,
                                color = when (sc.ok) {
                                    true -> MaterialTheme.colorScheme.primary
                                    false -> MaterialTheme.colorScheme.error
                                    null -> MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }

                        Spacer(Modifier.size(8.dp))
                        DownloadSection(dl, s.selectedFirmware, onDownload, vm::pauseDownload)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::scan, enabled = !s.busy) { Text("Scan again") }
                Button(
                    onClick = { confirmBoot = true },
                    enabled = !s.busy && s.identity?.mode == AppleMode.RECOVERY,
                ) { Text("Try normal boot") }
            }
            Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) {
                Text("Restore iOS (coming in a later version)")
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Log", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = onCopyLog) { Text("Copy") }
                    }
                    SelectionContainer {
                        Text(
                            vm.log.joinToString("\n"),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }

    if (confirmBoot) {
        AlertDialog(
            onDismissRequest = { confirmBoot = false },
            title = { Text("Try a normal boot?") },
            text = {
                Text(
                    "This tells the iPhone to leave recovery mode and start iOS. It doesn't erase anything. " +
                        "If iOS is damaged, the iPhone will simply come back to the recovery screen."
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmBoot = false; vm.tryNormalBoot() }) { Text("Boot normally") }
            },
            dismissButton = { TextButton(onClick = { confirmBoot = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DownloadSection(dl: DownloadStatus, fw: Firmware?, onDownload: () -> Unit, onPause: () -> Unit) {
    fun gb(b: Long) = "%.2f GB".format(b / 1e9)
    when (dl) {
        is DownloadStatus.Running -> {
            val f = if (dl.total > 0) dl.done.toFloat() / dl.total else 0f
            Text(if (dl.phase == "verifying") "Checking the file… ${(f * 100).toInt()}%"
                 else "Downloading: ${gb(dl.done)} of ${gb(dl.total)} (${(f * 100).toInt()}%)")
            LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
            if (dl.phase != "verifying") OutlinedButton(onClick = onPause) { Text("Pause") }
        }
        is DownloadStatus.Paused -> {
            Text("Paused at ${gb(dl.done)} of ${gb(dl.total)}")
            LinearProgressIndicator(progress = { if (dl.total > 0) dl.done.toFloat() / dl.total else 0f },
                modifier = Modifier.fillMaxWidth())
            Button(onClick = onDownload) { Text("Resume download") }
        }
        is DownloadStatus.Done -> Text("✓ Firmware downloaded and verified: ${dl.file.name}",
            color = MaterialTheme.colorScheme.primary)
        is DownloadStatus.Failed -> {
            Text(dl.message, color = MaterialTheme.colorScheme.error)
            Button(onClick = onDownload) { Text("Retry download") }
        }
        DownloadStatus.Idle -> fw?.let {
            Text("Wi-Fi recommended. Keep the Fold charging: it takes a while.",
                style = MaterialTheme.typography.bodySmall)
            Button(onClick = onDownload) { Text("Download iOS ${it.version} (${"%.1f".format(it.sizeBytes / 1e9)} GB)") }
        }
    }
}

@Composable
private fun Field(label: String, value: String) {
    Row {
        Text(label, fontWeight = FontWeight.Medium, modifier = Modifier.widthIn(min = 110.dp))
        Text(value)
    }
}
