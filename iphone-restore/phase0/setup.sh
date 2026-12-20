#!/data/data/com.termux/files/usr/bin/bash
# Phase 0 setup: run once inside Termux on the Fold.
set -e
pkg update -y
pkg install -y clang libusb termux-api pkg-config
cd "$(dirname "$0")"
clang -Wall -O2 -o dfu-probe dfu-probe.c $(pkg-config --cflags --libs libusb-1.0)
echo "Built ./dfu-probe. Now plug in the iPhone (in DFU mode) and run ./run.sh"
