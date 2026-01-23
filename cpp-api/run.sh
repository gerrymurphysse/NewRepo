#!/bin/bash

# CSV API Server Run Script

echo "================================"
echo "Starting CSV API Server"
echo "================================"
echo ""

# Check if build exists
if [ ! -f "build/csv_api_server" ]; then
    echo "Error: Server executable not found."
    echo "Please build the project first:"
    echo "  ./build.sh"
    exit 1
fi

# Create necessary directories
mkdir -p csv_data
mkdir -p upload_history

# Run server
cd build
echo "Server starting on port 8443..."
echo "Web interface: http://localhost:8443/"
echo "API endpoint: http://localhost:8443/api/"
echo ""
echo "Press Ctrl+C to stop the server"
echo ""
./csv_api_server
