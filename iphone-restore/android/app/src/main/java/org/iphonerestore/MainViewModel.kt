package org.iphonerestore

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val ACTION_USB_PERMISSION = "org.iphonerestore.USB_PERMISSION"
private const val APPLE_VID = 0x05AC

data class UiState(
    val status: String = "Plug in the iPhone",
    val detail: String = "Connect it with a USB-C to Lightning cable, then put it in recovery or DFU mode.",
    val identity: DeviceIdentity? = null,
    val model: DeviceModel? = null,
    val firmwares: List<Firmware> = emptyList(),
    val busy: Boolean = false,
)

class MainViewModel(private val app: Application) : AndroidViewModel(app) {
    private val usb = app.getSystemService(UsbManager::class.java)

    var state by mutableStateOf(UiState())
        private set
    val log = mutableStateListOf<String>()
    val libusbVersion: String = runCatching { NativeUsb.libusbVersion() }.getOrElse { "not loaded" }

    init {
        log("App started, libusb $libusbVersion")
    }

    fun log(msg: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        log.add("$t  $msg")
    }

    private fun appleDevice(): UsbDevice? =
        usb.deviceList.values.firstOrNull { it.vendorId == APPLE_VID }

    fun scan() {
        if (state.busy) return
        val dev = appleDevice()
        if (dev == null) {
            log("Scan: no Apple device on USB (${usb.deviceList.size} USB device(s) in total)")
            state = UiState(
                status = "No iPhone connected",
                detail = "Connect the iPhone and put it in recovery mode: Volume Up, Volume Down, then hold Side " +
                    "until the cable-and-computer screen appears.",
            )
            return
        }
        log("Found Apple device %04x:%04x at %s".format(dev.vendorId, dev.productId, dev.deviceName))
        if (!usb.hasPermission(dev)) {
            requestPermission(dev)
            return
        }
        probe(dev)
    }

    private fun requestPermission(dev: UsbDevice) {
        log("Asking for USB permission")
        state = state.copy(status = "Waiting for USB permission", detail = "Tap OK on the pop-up.")
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(app.packageName)
        val pi = PendingIntent.getBroadcast(
            app, 0, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        usb.requestPermission(dev, pi)
    }

    fun onPermissionResult(granted: Boolean) {
        log("USB permission ${if (granted) "granted" else "refused"}")
        if (granted) scan() else state = UiState(
            status = "USB permission refused",
            detail = "The app can't talk to the iPhone without it. Tap Scan to ask again.",
        )
    }

    fun onDetached(dev: UsbDevice?) {
        if (dev != null && dev.vendorId != APPLE_VID) return
        log("iPhone disconnected")
        state = UiState(status = "iPhone disconnected", detail = "Plug it back in to continue.")
    }

    private fun <T> withConnection(dev: UsbDevice, block: (Int) -> T): T {
        val conn = usb.openDevice(dev) ?: throw IOException("Android refused to open the USB device")
        try {
            return block(conn.fileDescriptor)
        } finally {
            conn.close()
        }
    }

    private fun probe(dev: UsbDevice) = viewModelScope.launch {
        state = state.copy(busy = true, status = "Reading iPhone…", detail = "")
        try {
            val native = withContext(Dispatchers.IO) { withConnection(dev) { NativeUsb.readIdentity(it) } }
            val id = DeviceIdentity.parse(native)
            log("Identity (${id.mode.label}): ${id.raw}")
            if (id.mode == AppleMode.NORMAL || id.mode == AppleMode.OTHER) {
                state = UiState(
                    identity = id,
                    status = "iPhone is in ${id.mode.label.lowercase()} mode",
                    detail = "This app works with iPhones in recovery or DFU mode. If the iPhone is running " +
                        "normally, there's nothing to fix here.",
                )
                return@launch
            }
            state = UiState(
                identity = id,
                busy = true,
                status = "iPhone in ${id.mode.label} mode",
                detail = "Looking up the exact model…",
            )
            lookupModel(id)
        } catch (e: Exception) {
            log("Error: ${e.message}")
            state = UiState(status = "Couldn't read the iPhone", detail = e.message ?: e.toString())
        }
    }

    private suspend fun lookupModel(id: DeviceIdentity) {
        val cpid = id.cpid
        val bdid = id.bdid
        var model: DeviceModel? = null
        var firmwares = emptyList<Firmware>()
        var detail = ""
        if (cpid != null && bdid != null) {
            try {
                model = FirmwareCatalog.findModel(cpid, bdid)
                if (model == null) {
                    log("Model lookup: no match for CPID %04X BDID %02X".format(cpid, bdid))
                } else {
                    log("Model: ${model.name} (${model.identifier}, ${model.boardConfig})")
                    firmwares = FirmwareCatalog.signedFirmwares(model.identifier)
                    log("Apple currently signs: " + firmwares.joinToString { "${it.version} (${it.buildId})" })
                }
            } catch (e: Exception) {
                log("Online lookup failed: ${e.message}")
                detail = "Couldn't reach the firmware catalogue (no internet?). Showing the chip family instead."
            }
        }
        state = state.copy(
            busy = false,
            model = model,
            firmwares = firmwares,
            detail = detail.ifEmpty {
                if (id.mode == AppleMode.RECOVERY)
                    "Connected. You can try a normal boot first: it keeps your data. A full restore arrives in a later version."
                else
                    "Connected in DFU mode. A full restore arrives in a later version."
            },
        )
    }

    /** Same as `irecovery -n`: tells iBoot to boot iOS normally. Data is untouched. */
    fun tryNormalBoot() {
        val dev = appleDevice() ?: return scan()
        viewModelScope.launch {
            state = state.copy(busy = true, status = "Asking the iPhone to boot normally…", detail = "")
            try {
                withContext(Dispatchers.IO) {
                    withConnection(dev) { fd ->
                        for (cmd in listOf("setenv auto-boot true", "saveenv", "reboot")) {
                            val r = NativeUsb.sendCommand(fd, cmd)
                            log("Command '$cmd' -> $r")
                            if (r < 0 && cmd != "reboot") throw IOException("'$cmd' failed (libusb error $r)")
                        }
                    }
                }
                state = UiState(
                    status = "Reboot sent",
                    detail = "Watch the iPhone. If iOS is healthy it starts normally within a minute or two. " +
                        "If it comes back to the recovery screen, iOS itself needs restoring.",
                )
            } catch (e: Exception) {
                log("Normal boot failed: ${e.message}")
                state = state.copy(busy = false, status = "Normal boot failed", detail = e.message ?: "")
            }
        }
    }

    fun logText(): String = buildString {
        appendLine("iPhone Restore 0.1 (Phase 1), libusb $libusbVersion")
        log.forEach { appendLine(it) }
    }
}
