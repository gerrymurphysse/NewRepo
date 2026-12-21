# iPhone restore from Android

Goal: an Android app (Samsung Galaxy Z Fold) that restores an iPhone stuck in
DFU/recovery mode over a USB-C cable, without a computer.

| Phase | What | Status |
|---|---|---|
| 0 | Feasibility test in Termux: can the Fold read the iPhone in DFU mode? | **passed** (Z Fold 8, no root, iPhone 12 in recovery mode) |
| 1 | Android app: detects the iPhone, identifies the model, lists signed iOS versions, "try normal boot" | **ready to test** ([APK](apk/iphone-restore-0.1-phase1.apk)) |
| 2 | Firmware (IPSW) download + Apple signing request | todo |
| 3 | Send iBSS/iBEC, reach recovery mode, handle reconnects | todo |
| 4 | In-app usbmux layer + full restore | todo |
| 5 | UI polish, DFU guides, logs | todo |

## Install the Phase 1 app on the Fold

1. On the Fold, open this link in Chrome and download the APK:
   https://github.com/gerrymurphysse/NewRepo/raw/claude/wonderful-mccarthy-q6t269/iphone-restore/apk/iphone-restore-0.1-phase1.apk
2. Open the downloaded file. Android will ask you to allow Chrome to
   "install unknown apps": allow it, go back, and tap **Install**.
   Google Play Protect may warn that it doesn't recognise the app: choose
   **Install anyway** (it's built from the source in this folder).
3. Put the iPhone in recovery mode and plug it in. Android asks
   "Open iPhone Restore to handle iPhone?": tick **Always open** and tap **OK**.
   That also gives the app USB access, now and every time the iPhone reconnects.

What the app does in this version:
- Shows the mode (DFU/recovery), the exact model and its chip/board IDs.
- Lists the iOS versions Apple currently signs for that model (online, via the ipsw.me catalogue).
- **Try normal boot** (recovery mode only): asks the iPhone to leave recovery and
  start iOS. It erases nothing. If iOS is damaged, the phone just returns to recovery.
- **Copy** the log to send it back for debugging.

Updates are signed with a new key each build session, so if Android refuses an
update ("package conflicts"), uninstall the old version first. The app stores no data.

## Build from source

```bash
cd android
export ANDROID_HOME=/path/to/android-sdk   # platform 36, NDK 28.2.13676358
./gradlew testDebugUnitTest assembleRelease
```

Phase 0 (Termux test) is in [phase0/README.md](phase0/README.md).

## Licences

libusb (vendored in `android/app/src/main/cpp/libusb`) is LGPL-2.1.
