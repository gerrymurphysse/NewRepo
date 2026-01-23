#!/bin/bash

# CSV API Server Build Script

echo "================================"
echo "CSV API Server Build Script"
echo "================================"
echo ""

# Check for required tools
echo "Checking prerequisites..."

if ! command -v cmake &> /dev/null; then
    echo "Error: CMake not found. Please install CMake 3.15 or higher."
    exit 1
fi

if ! command -v g++ &> /dev/null && ! command -v clang++ &> /dev/null; then
    echo "Error: No C++ compiler found. Please install g++ or clang++."
    exit 1
fi

echo "Prerequisites OK"
echo ""

# Create build directory
echo "Creating build directory..."
mkdir -p build
cd build

# Run CMake
echo "Running CMake..."
cmake .. || {
    echo "Error: CMake configuration failed"
    exit 1
}

# Build
echo "Building project..."
make -j$(nproc) || {
    echo "Error: Build failed"
    exit 1
}

echo ""
echo "================================"
echo "Build completed successfully!"
echo "================================"
echo ""
echo "To run the server:"
echo "  cd build"
echo "  ./csv_api_server"
echo ""
echo "Or use the run script:"
echo "  ./run.sh"
echo ""
