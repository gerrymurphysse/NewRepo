/*
 * dfu-probe: Phase 0 feasibility test for restoring an iPhone from Android.
 *
 * Opens a USB device from a file descriptor handed over by Android
 * (via `termux-usb -e`), checks whether it is an iPhone in DFU or recovery
 * mode, and decodes the identity string the bootrom reports (chip ID,
 * board ID, ECID). That string also tells us which iPhone generation it is.
 *
 * Usage:
 *   termux-usb -r -e ./dfu-probe /dev/bus/usb/001/002   (on the phone)
 *   ./dfu-probe --parse "CPID:8101 CPRV:11 ... ECID:..."  (offline test)
 *
 * Exit codes: 0 = iPhone in DFU/recovery found, 1 = error,
 *             2 = not an Apple device, 3 = Apple device in normal mode.
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <libusb-1.0/libusb.h>

#define APPLE_VID 0x05AC

struct chip { unsigned cpid; const char *chip; const char *iphones; };

static const struct chip CHIPS[] = {
    { 0x8950, "A6",  "iPhone 5, 5c" },
    { 0x8960, "A7",  "iPhone 5s" },
    { 0x7000, "A8",  "iPhone 6, 6 Plus" },
    { 0x8000, "A9 (Samsung)", "iPhone 6s, 6s Plus, SE (1st gen)" },
    { 0x8003, "A9 (TSMC)",    "iPhone 6s, 6s Plus, SE (1st gen)" },
    { 0x8010, "A10", "iPhone 7, 7 Plus" },
    { 0x8015, "A11", "iPhone 8, 8 Plus, X" },
    { 0x8020, "A12", "iPhone XS, XS Max, XR" },
    { 0x8030, "A13", "iPhone 11, 11 Pro, 11 Pro Max, SE (2nd gen)" },
    { 0x8101, "A14", "iPhone 12, 12 mini, 12 Pro, 12 Pro Max" },
    { 0x8110, "A15", "iPhone 13 series, 14, 14 Plus, SE (3rd gen)" },
    { 0x8120, "A16", "iPhone 14 Pro, 14 Pro Max (Lightning) / 15, 15 Plus (USB-C)" },
    { 0x8130, "A17 Pro", "iPhone 15 Pro, 15 Pro Max" },
};

static const char *mode_name(uint16_t pid)
{
    if (pid == 0x1227) return "DFU";
    if (pid >= 0x1280 && pid <= 0x1283) return "Recovery";
    return NULL;
}

/* Find "KEY:value" in the identity string; copies value (up to space). */
static int get_field(const char *s, const char *key, char *out, size_t outlen)
{
    size_t klen = strlen(key);
    const char *p = s;
    while ((p = strstr(p, key)) != NULL) {
        if ((p == s || p[-1] == ' ') && p[klen] == ':') {
            p += klen + 1;
            size_t n = 0;
            if (*p == '[') {               /* bracketed value, e.g. SRTG:[iBoot-...] */
                p++;
                while (p[n] && p[n] != ']' && n + 1 < outlen) n++;
            } else {
                while (p[n] && p[n] != ' ' && n + 1 < outlen) n++;
            }
            memcpy(out, p, n);
            out[n] = '\0';
            return 1;
        }
        p += klen;
    }
    return 0;
}

static void report(const char *mode, const char *ident, int live)
{
    char cpid[16] = "", bdid[16] = "", ecid[32] = "", srtg[64] = "", cprv[16] = "";
    get_field(ident, "CPID", cpid, sizeof cpid);
    get_field(ident, "CPRV", cprv, sizeof cprv);
    get_field(ident, "BDID", bdid, sizeof bdid);
    get_field(ident, "ECID", ecid, sizeof ecid);
    get_field(ident, "SRTG", srtg, sizeof srtg);

    printf("\n=== iPhone found ===\n");
    printf("Mode        : %s\n", mode ? mode : "unknown");
    printf("Raw identity: %s\n", ident);
    printf("Chip ID     : %s\n", cpid[0] ? cpid : "?");
    printf("Chip rev    : %s\n", cprv[0] ? cprv : "?");
    printf("Board ID    : %s\n", bdid[0] ? bdid : "?");
    printf("ECID        : %s\n", ecid[0] ? ecid : "?");
    if (srtg[0]) printf("Bootrom     : %s\n", srtg);

    unsigned c = (unsigned)strtoul(cpid, NULL, 16);
    const struct chip *hit = NULL;
    for (size_t i = 0; i < sizeof CHIPS / sizeof CHIPS[0]; i++)
        if (CHIPS[i].cpid == c) hit = &CHIPS[i];

    if (hit)
        printf("Model       : %s chip -> %s\n", hit->chip, hit->iphones);
    else
        printf("Model       : chip %s is not in this table (probably iPhone 16 or newer)\n",
               cpid[0] ? cpid : "?");
    if (live) printf("\nPhase 0 PASSED: the Fold can talk to the iPhone over USB.\n");
    printf("Copy the 'Raw identity' line back to Claude to pin down the exact model.\n");
}

static int probe_fd(int fd)
{
    libusb_context *ctx = NULL;
    libusb_device_handle *h = NULL;
    int rc = 1;

    /* Android: no device scanning allowed, we only get this one fd. */
#ifdef LIBUSB_OPTION_NO_DEVICE_DISCOVERY
    libusb_set_option(NULL, LIBUSB_OPTION_NO_DEVICE_DISCOVERY);
#else
    libusb_set_option(NULL, LIBUSB_OPTION_WEAK_AUTHORITY);
#endif
    int r = libusb_init(&ctx);
    if (r < 0) { fprintf(stderr, "libusb_init: %s\n", libusb_error_name(r)); return 1; }

    r = libusb_wrap_sys_device(ctx, (intptr_t)fd, &h);
    if (r < 0) { fprintf(stderr, "libusb_wrap_sys_device: %s\n", libusb_error_name(r)); goto out; }

    struct libusb_device_descriptor d;
    r = libusb_get_device_descriptor(libusb_get_device(h), &d);
    if (r < 0) { fprintf(stderr, "get_device_descriptor: %s\n", libusb_error_name(r)); goto out; }

    printf("USB device %04x:%04x\n", d.idVendor, d.idProduct);
    if (d.idVendor != APPLE_VID) {
        printf("Not an Apple device, skipping.\n");
        rc = 2; goto out;
    }

    const char *mode = mode_name(d.idProduct);
    if (!mode) {
        printf("This is an Apple device in normal (booted) mode, not DFU/recovery.\n"
               "Put the iPhone into DFU mode and run this again.\n");
        rc = 3; goto out;
    }

    unsigned char ident[256] = "";
    r = libusb_get_string_descriptor_ascii(h, d.iSerialNumber, ident, sizeof ident);
    if (r < 0) { fprintf(stderr, "read identity string: %s\n", libusb_error_name(r)); goto out; }

    report(mode, (const char *)ident, 1);
    rc = 0;
out:
    if (h) libusb_close(h);
    libusb_exit(ctx);
    return rc;
}

int main(int argc, char **argv)
{
    if (argc >= 3 && strcmp(argv[1], "--parse") == 0) {
        report("(offline test)", argv[2], 0);
        return 0;
    }
    /* termux-usb passes the fd as the first argument; newer versions also set TERMUX_USB_FD. */
    const char *fdstr = getenv("TERMUX_USB_FD");
    if (!fdstr && argc >= 2) fdstr = argv[1];
    if (!fdstr) {
        fprintf(stderr, "Run me through termux-usb: termux-usb -r -e %s <device>\n", argv[0]);
        return 1;
    }
    return probe_fd(atoi(fdstr));
}
