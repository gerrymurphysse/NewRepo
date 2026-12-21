# iPhone restore from Android

Goal: an Android app (Samsung Galaxy Z Fold) that restores an iPhone stuck in
DFU/recovery mode over a USB-C cable, without a computer.

| Phase | What | Status |
|---|---|---|
| 0 | Feasibility test in Termux: can the Fold read the iPhone in DFU mode? | **passed** (Z Fold 8, no root, iPhone 12 in recovery mode) |
| 1 | Android app: detects the iPhone, identifies the model, lists signed iOS versions, "try normal boot" | **done** |
| 2 | Reads the firmware manifest remotely, asks Apple to sign for this iPhone, resumable background download with SHA-1 check | **ready to test** ([APK](apk/iphone-restore-0.2-phase2.apk)) |
| 3 | Send iBSS/iBEC, reach recovery mode, handle reconnects | todo |
| 4 | In-app usbmux layer + full restore | todo |
| 5 | UI polish, DFU guides, logs | todo |

## Install the app on the Fold

1. On the Fold, open this link in Chrome and download the APK:
   https://github.com/gerrymurphysse/NewRepo/raw/claude/wonderful-mccarthy-q6t269/iphone-restore/apk/iphone-restore-0.2-phase2.apk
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
- **Check with Apple**: reads the firmware's BuildManifest straight out of the
  IPSW on Apple's servers (a few MB, using HTTP range requests) and sends a
  signing request for this iPhone's ECID to Apple (gs.apple.com). A tick means
  Apple will allow that iOS version to be installed.
- **Download**: fetches the IPSW (about 12 GB for an iPhone 12) in the
  background with a progress notification. It resumes if the connection drops
  or you pause, then checks the SHA-1. Files go to
  `Android/data/org.iphonerestore/files/firmware/`.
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

Apple's signing server uses Apple's private root certificate, so the app ships
`apple_root_ca.pem` (Apple Root CA, SHA-256
`B0:B1:73:0E:CB:C7:FF:45:05:14:2C:49:F1:29:5E:6E:DA:6B:CA:ED:7E:2C:68:C5:BE:91:B5:A1:10:01:F0:24`)
and trusts it only for that connection.

Online tests (real Apple servers): `ONLINE_TESTS=1 ./gradlew testDebugUnitTest`.
