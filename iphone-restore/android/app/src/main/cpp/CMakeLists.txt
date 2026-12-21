cmake_minimum_required(VERSION 3.22.1)
project(iphonerestore C)

set(LIBUSB_DIR ${CMAKE_CURRENT_SOURCE_DIR}/libusb)
add_library(usb-1.0 STATIC
    ${LIBUSB_DIR}/libusb/core.c
    ${LIBUSB_DIR}/libusb/descriptor.c
    ${LIBUSB_DIR}/libusb/hotplug.c
    ${LIBUSB_DIR}/libusb/io.c
    ${LIBUSB_DIR}/libusb/sync.c
    ${LIBUSB_DIR}/libusb/strerror.c
    ${LIBUSB_DIR}/libusb/os/linux_usbfs.c
    ${LIBUSB_DIR}/libusb/os/events_posix.c
    ${LIBUSB_DIR}/libusb/os/threads_posix.c
    ${LIBUSB_DIR}/libusb/os/linux_netlink.c)
target_include_directories(usb-1.0
    PRIVATE ${LIBUSB_DIR}/android ${LIBUSB_DIR}/libusb/os
    PUBLIC ${LIBUSB_DIR}/libusb)
target_compile_options(usb-1.0 PRIVATE -fvisibility=hidden -pthread -Wno-unused-parameter)
target_link_libraries(usb-1.0 PRIVATE log)

add_library(iphonerestore SHARED native.c)
target_link_libraries(iphonerestore PRIVATE usb-1.0 log)
