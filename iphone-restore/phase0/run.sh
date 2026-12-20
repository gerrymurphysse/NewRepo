#!/data/data/com.termux/files/usr/bin/bash
# Phase 0 test: finds the iPhone among connected USB devices and probes it.
cd "$(dirname "$0")"
[ -x ./dfu-probe ] || { echo "Run ./setup.sh first."; exit 1; }

devices=$(termux-usb -l | tr -d '[]", ' | tr '\n' ' ')
if [ -z "${devices// }" ]; then
  echo "No USB devices seen. Check the cable and that the Fold shows a USB notification."
  exit 1
fi

for dev in $devices; do
  echo "--- Trying $dev (accept the permission pop-up on screen) ---"
  termux-usb -r -e ./dfu-probe "$dev"
  case $? in
    0) exit 0 ;;
    3) exit 3 ;;
  esac
done
echo "No iPhone in DFU/recovery mode found."
exit 1
