#!/bin/bash

# CSV API Server Setup Script
# This script installs dependencies for the CSV API Server

echo "================================"
echo "CSV API Server Setup"
echo "================================"
echo ""

# Detect OS
if [ -f /etc/os-release ]; then
    . /etc/os-release
    OS=$ID
else
    echo "Error: Cannot detect operating system"
    exit 1
fi

echo "Detected OS: $OS"
echo ""

# Install dependencies based on OS
case $OS in
    ubuntu|debian)
        echo "Installing dependencies for Ubuntu/Debian..."
        sudo apt-get update
        sudo apt-get install -y \
            build-essential \
            cmake \
            libssl-dev \
            libjsoncpp-dev \
            git \
            pkg-config
        ;;

    fedora|rhel|centos)
        echo "Installing dependencies for Fedora/RHEL/CentOS..."
        sudo dnf install -y \
            gcc-c++ \
            cmake \
            openssl-devel \
            jsoncpp-devel \
            git
        ;;

    arch|manjaro)
        echo "Installing dependencies for Arch Linux..."
        sudo pacman -S --needed \
            base-devel \
            cmake \
            openssl \
            jsoncpp \
            git
        ;;

    *)
        echo "Error: Unsupported operating system: $OS"
        echo "Please install the following packages manually:"
        echo "  - C++20 compiler (gcc/clang)"
        echo "  - CMake 3.15+"
        echo "  - OpenSSL development libraries"
        echo "  - JsonCpp library"
        exit 1
        ;;
esac

echo ""
echo "Installing Crow C++ Framework..."
mkdir -p external
cd external

if [ ! -d "Crow" ]; then
    git clone https://github.com/CrowCpp/Crow.git
    echo "Crow framework installed"
else
    echo "Crow framework already installed"
fi

echo ""
echo "Installing cpp-base64 library..."
if [ ! -d "cpp-base64" ]; then
    git clone https://github.com/ReneNyffenegger/cpp-base64.git
    echo "cpp-base64 installed"
else
    echo "cpp-base64 already installed"
fi

cd ..

echo ""
echo "================================"
echo "Setup completed successfully!"
echo "================================"
echo ""
echo "Next steps:"
echo "  1. Build the project: ./build.sh"
echo "  2. Run the server: ./run.sh"
echo ""
echo "For HTTPS support (optional):"
echo "  cd certs"
echo "  openssl req -x509 -newkey rsa:4096 -keyout server.key -out server.crt -days 365 -nodes"
echo ""
