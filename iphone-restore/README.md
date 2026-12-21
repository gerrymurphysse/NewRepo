# iPhone restore from Android

Goal: an Android app (Samsung Galaxy Z Fold) that restores an iPhone stuck in
DFU/recovery mode over a USB-C cable, without a computer.

| Phase | What | Status |
|---|---|---|
| 0 | Feasibility test in Termux: can the Fold read the iPhone in DFU mode? | **passed** (Z Fold 8, no root, iPhone 12 in recovery mode) |
| 1 | Android project + native libraries (libusb, libirecovery, libimobiledevice…) | todo |
| 2 | Firmware (IPSW) download + Apple signing request | todo |
| 3 | Send iBSS/iBEC, reach recovery mode, handle reconnects | todo |
| 4 | In-app usbmux layer + full restore | todo |
| 5 | UI polish, DFU guides, logs | todo |

See [phase0/README.md](phase0/README.md).
