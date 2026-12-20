# Phase 0: can the Fold talk to the iPhone?

This test checks the one thing the whole project depends on: that an Android
app, **without root**, can open the iPhone over USB while it is in DFU mode
and read its identity. As a bonus, the output tells you **which iPhone model
you have**.

Nothing here writes to the iPhone. It only reads.

## 1. Install the apps (on the Fold)

Install **Termux** and **Termux:API** from **F-Droid** (https://f-droid.org).
Both must come from the same place: the Play Store versions of Termux don't
work with the F-Droid Termux:API and vice versa.

## 2. Get these files onto the Fold

In Termux:

```bash
pkg install -y git
git clone -b claude/wonderful-mccarthy-q6t269 https://github.com/gerrymurphysse/NewRepo.git
cd NewRepo/iphone-restore/phase0
bash setup.sh
```

(The repo is private, so git will ask for your GitHub username and a
personal access token as the password. Alternatively download the 4 files in
this folder through the GitHub app/website and copy them into Termux.)

## 3. Work out the model first (helps pick the right DFU buttons)

Quick physical checks, no tools needed:

- **Port on the bottom:** USB-C means iPhone 15 or newer. Lightning means 14 or older.
- **Home button?** Yes means iPhone 8 or older, or an SE.
- **Model number:** printed tiny on the back (older models) or, on iPhone X and
  later, inside the SIM tray slot. It starts with **A** (e.g. A2172). Tell
  Claude this number and it can name the exact model.
- **Back cameras:** 1, 2 or 3 lenses narrows it down further.

## 4. Put the iPhone into DFU mode

Connect it to the Fold with the cable first. The screen stays **completely
black** in DFU mode (an Apple logo or a cable/computer picture means recovery
mode, which is also fine for this test).

**iPhone 8 and newer (including SE 2nd/3rd gen), all USB-C models:**
1. Press and release **Volume Up**.
2. Press and release **Volume Down**.
3. Hold **Side** until the screen goes black (about 10 s).
4. Keep holding Side, and also hold **Volume Down** for 5 s.
5. Release **Side**, keep holding **Volume Down** for another 10 s.

**iPhone 7 / 7 Plus:** hold **Side + Volume Down** for 8 s, release Side,
keep holding Volume Down for 5 s more.

**iPhone 6s and older, SE (1st gen):** hold **Side (or Top) + Home** for 8 s,
release Side, keep holding Home for 5 s more.

If the Apple logo appears, you held too long. Start again.

## 5. Run the test

```bash
bash run.sh
```

Tap **OK** on the USB permission pop-up. You should see something like:

```
USB device 05ac:1227
=== iPhone found ===
Mode        : DFU
Raw identity: CPID:8101 CPRV:11 ... BDID:0C ECID:...
Model       : A14 chip -> iPhone 12, 12 mini, 12 Pro, 12 Pro Max
Phase 0 PASSED: the Fold can talk to the iPhone over USB.
```

Send the **Raw identity** line back to Claude. The board ID (BDID) in it
pins down the exact model, which Phase 2 needs to choose the right firmware.
The ECID is the device's unique chip ID: fine to share with Claude, but don't
post it publicly.

## What results mean

| You see | Meaning |
|---|---|
| `Phase 0 PASSED` | Works. On to Phase 1. |
| `05ac:12xx ... normal (booted) mode` | The iPhone isn't in DFU yet. Retry step 4. |
| `No USB devices seen` | Cable or adapter problem, or the Fold isn't in USB host mode. Try another cable. |
| `libusb_wrap_sys_device` error | Send Claude the full output. |

## Offline check (no iPhone needed)

```bash
./dfu-probe --parse "CPID:8030 BDID:04 ECID:0123"
```
