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
import org.iphonerestore.restore.BuildManifest
import org.iphonerestore.restore.RemoteZip
import org.iphonerestore.restore.Tss
import org.iphonerestore.restore.TssDevice
import org.iphonerestore.restore.TssResult
import android.os.StatFs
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
    val selected: Int = 0,
    val signing: SigningCheck? = null,
    val busy: Boolean = false,
) {
    val selectedFirmware get() = firmwares.getOrNull(selected)
}

data class SigningCheck(val ok: Boolean?, val text: String)

class MainViewModel(private val app: Application) : AndroidViewModel(app) {
    private val usb = app.getSystemService(UsbManager::class.java)

    var state by mutableStateOf(UiState())
        private set
    val log = mutableStateListOf<String>()
    val libusbVersion: String = runCatching { NativeUsb.libusbVersion() }.getOrElse { "not loaded" }
    val download = DownloadService.status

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
        state = state.copy(
            busy = false,
            status = "iPhone disconnected",
            detail = "Plug it back in to continue. A firmware download keeps going without it.",
        )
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
            val (native, extra) = withContext(Dispatchers.IO) {
                withConnection(dev) { fd ->
                    NativeUsb.readIdentity(fd) to (1..4).joinToString(" ") { i -> NativeUsb.readString(fd, i) }
                }
            }
            val id = DeviceIdentity.parse(native).withExtra(extra)
            log("Nonce: " + if (id.apNonce != null) "read from device" else "not reported (a random one is used for the check)")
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
        firmwares.firstOrNull()?.let { DownloadService.refreshFromDisk(app, it) }
        state = state.copy(
            busy = false,
            model = model,
            firmwares = firmwares,
            selected = 0,
            signing = null,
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

    fun select(index: Int) {
        val fw = state.firmwares.getOrNull(index) ?: return
        state = state.copy(selected = index, signing = null)
        DownloadService.refreshFromDisk(app, fw)
    }

    /** Reads the firmware's BuildManifest remotely and asks Apple to sign it for this iPhone. */
    fun checkSigning() {
        val id = state.identity ?: return
        val fw = state.selectedFirmware ?: return
        val ecid = id.ecidValue
        val cpid = id.cpid
        val bdid = id.bdid
        if (ecid == null || cpid == null || bdid == null) {
            state = state.copy(signing = SigningCheck(false, "The iPhone didn't report its ECID/chip/board. Reconnect it in recovery mode."))
            return
        }
        viewModelScope.launch {
            state = state.copy(busy = true, signing = SigningCheck(null, "Reading the firmware's manifest…"))
            try {
                val result = withContext(Dispatchers.IO) {
                    val manifest = BuildManifest.parse(RemoteZip(fw.url).read("BuildManifest.plist"))
                    log("Manifest: iOS ${manifest.productVersion} (${manifest.productBuild}), ${manifest.identities.size} build identities")
                    val identity = manifest.eraseIdentity(cpid, bdid)
                        ?: throw IOException("This firmware has no restore identity for board %02X".format(bdid))
                    withContext(Dispatchers.Main) { state = state.copy(signing = SigningCheck(null, "Asking Apple…")) }
                    Tss.send(
                        Tss.buildRequest(
                            identity,
                            TssDevice(ecid, cpid, bdid, id.apNonce, id.sepNonce, id.mode == AppleMode.DFU),
                        ),
                    )
                }
                val check = when (result) {
                    is TssResult.Signed -> {
                        log("Apple signed iOS ${fw.version} for this iPhone (ticket ${result.apImg4Ticket.size} bytes)")
                        SigningCheck(true, "Apple will install iOS ${fw.version} on this iPhone.")
                    }
                    is TssResult.Refused -> {
                        log("Apple refused: ${result.status} ${result.message}")
                        SigningCheck(false, "Apple refused (${result.status}): ${result.message}")
                    }
                }
                state = state.copy(busy = false, signing = check)
            } catch (e: Exception) {
                log("Signing check failed: ${e.message}")
                state = state.copy(busy = false, signing = SigningCheck(false, "Check failed: ${e.message}"))
            }
        }
    }

    /** Returns an error message, or null if the download started. */
    fun startDownload(): String? {
        val fw = state.selectedFirmware ?: return "Pick an iOS version first"
        val dir = DownloadService.firmwareDir(app)
        val part = java.io.File(dir, fw.fileName + ".part")
        val needed = fw.sizeBytes - (if (part.exists()) part.length() else 0) + 500_000_000L
        val free = StatFs(dir.path).availableBytes
        if (free < needed) {
            val msg = "Not enough space: need %.1f GB free, have %.1f GB.".format(needed / 1e9, free / 1e9)
            log(msg)
            return msg
        }
        log("Downloading ${fw.fileName} (%.1f GB) to ${dir.path}".format(fw.sizeBytes / 1e9))
        DownloadService.start(app, fw)
        return null
    }

    fun pauseDownload() {
        log("Pausing download")
        DownloadService.pause(app)
    }

    fun logText(): String = buildString {
        appendLine("iPhone Restore 0.2 (Phase 2), libusb $libusbVersion")
        log.forEach { appendLine(it) }
    }
}
