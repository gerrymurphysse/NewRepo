/*
 * JNI bridge between the Kotlin app and libusb.
 *
 * Android does not let apps scan /dev/bus/usb, so every call receives the
 * file descriptor that UsbManager.openDevice() returned and wraps it with
 * libusb_wrap_sys_device(). libusb never closes that fd; Kotlin owns it.
 */
#include <jni.h>
#include <stdio.h>
#include <string.h>
#include <pthread.h>
#include <android/log.h>
#include "libusb.h"

#define TAG "iphonerestore-native"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

static libusb_context *g_ctx;
static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;

static int ensure_ctx(void)
{
    int r = 0;
    pthread_mutex_lock(&g_lock);
    if (!g_ctx) {
        const struct libusb_init_option opts[] = {
            { .option = LIBUSB_OPTION_NO_DEVICE_DISCOVERY },
        };
        r = libusb_init_context(&g_ctx, opts, 1);
        if (r < 0) g_ctx = NULL;
    }
    pthread_mutex_unlock(&g_lock);
    return r;
}

static void throw_io(JNIEnv *env, const char *what, int err)
{
    char msg[160];
    snprintf(msg, sizeof msg, "%s: %s", what, libusb_error_name(err));
    jclass cls = (*env)->FindClass(env, "java/io/IOException");
    if (cls) (*env)->ThrowNew(env, cls, msg);
}

static libusb_device_handle *open_fd(JNIEnv *env, jint fd)
{
    int r = ensure_ctx();
    if (r < 0) { throw_io(env, "libusb init", r); return NULL; }
    libusb_device_handle *h = NULL;
    r = libusb_wrap_sys_device(g_ctx, (intptr_t)fd, &h);
    if (r < 0) { throw_io(env, "open USB device", r); return NULL; }
    return h;
}

JNIEXPORT jstring JNICALL
Java_org_iphonerestore_NativeUsb_libusbVersion(JNIEnv *env, jclass cls)
{
    const struct libusb_version *v = libusb_get_version();
    char buf[64];
    snprintf(buf, sizeof buf, "%u.%u.%u.%u", v->major, v->minor, v->micro, v->nano);
    return (*env)->NewStringUTF(env, buf);
}

/* Returns "VVVV:PPPP|<identity string>" where identity is the USB serial
 * string; in DFU/recovery mode it holds CPID/BDID/ECID etc. */
JNIEXPORT jstring JNICALL
Java_org_iphonerestore_NativeUsb_readIdentity(JNIEnv *env, jclass cls, jint fd)
{
    libusb_device_handle *h = open_fd(env, fd);
    if (!h) return NULL;

    struct libusb_device_descriptor d;
    int r = libusb_get_device_descriptor(libusb_get_device(h), &d);
    if (r < 0) { libusb_close(h); throw_io(env, "read device descriptor", r); return NULL; }

    unsigned char ident[256] = "";
    if (d.iSerialNumber) {
        r = libusb_get_string_descriptor_ascii(h, d.iSerialNumber, ident, sizeof ident);
        if (r < 0) { libusb_close(h); throw_io(env, "read identity string", r); return NULL; }
    }
    libusb_close(h);

    char out[300];
    snprintf(out, sizeof out, "%04x:%04x|%s", d.idVendor, d.idProduct, ident);
    LOGI("identity %s", out);
    return (*env)->NewStringUTF(env, out);
}

/* Sends an iBoot command (recovery mode only), the same way irecovery does:
 * vendor control request 0 carrying the NUL-terminated command text.
 * Returns bytes sent, or a negative libusb error code (a reboot command
 * typically "fails" because the device drops off the bus). */
JNIEXPORT jint JNICALL
Java_org_iphonerestore_NativeUsb_sendCommand(JNIEnv *env, jclass cls, jint fd, jstring jcmd)
{
    libusb_device_handle *h = open_fd(env, fd);
    if (!h) return LIBUSB_ERROR_IO;

    const char *cmd = (*env)->GetStringUTFChars(env, jcmd, NULL);
    size_t len = strlen(cmd) + 1;
    LOGI("send command '%s'", cmd);
    int r = libusb_control_transfer(h, 0x40, 0, 0, 0,
                                    (unsigned char *)cmd, (uint16_t)len, 5000);
    (*env)->ReleaseStringUTFChars(env, jcmd, cmd);
    libusb_close(h);
    return r;
}

/* Reads USB string descriptor [index] as ASCII; returns "" if it doesn't exist. */
JNIEXPORT jstring JNICALL
Java_org_iphonerestore_NativeUsb_readString(JNIEnv *env, jclass cls, jint fd, jint index)
{
    libusb_device_handle *h = open_fd(env, fd);
    if (!h) return NULL;
    unsigned char buf[256] = "";
    int r = libusb_get_string_descriptor_ascii(h, (uint8_t)index, buf, sizeof buf);
    libusb_close(h);
    if (r < 0) buf[0] = '\0';
    return (*env)->NewStringUTF(env, (const char *)buf);
}
