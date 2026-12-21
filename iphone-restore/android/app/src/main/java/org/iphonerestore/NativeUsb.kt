package org.iphonerestore

/** libusb, driven through a file descriptor from Android's UsbManager. */
object NativeUsb {
    init {
        System.loadLibrary("iphonerestore")
    }

    @JvmStatic external fun libusbVersion(): String

    /** Returns "vvvv:pppp|identity" (hex vendor:product, then the USB serial string). */
    @JvmStatic external fun readIdentity(fd: Int): String

    /** Sends an iBoot command in recovery mode. Returns bytes sent or a negative libusb error. */
    @JvmStatic external fun sendCommand(fd: Int, command: String): Int
}
