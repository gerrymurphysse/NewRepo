cmake_minimum_required(VERSION 3.15)
project(csv_api_server VERSION 1.0.0 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Find required packages
find_package(Threads REQUIRED)
find_package(OpenSSL REQUIRED)

# Include directories
include_directories(
    ${PROJECT_SOURCE_DIR}/include
    ${PROJECT_SOURCE_DIR}/external
)

# Add executable
add_executable(csv_api_server
    src/main.cpp
)

# Link libraries
target_link_libraries(csv_api_server
    Threads::Threads
    OpenSSL::SSL
    OpenSSL::Crypto
    jsoncpp
)

# Install targets
install(TARGETS csv_api_server DESTINATION bin)
install(DIRECTORY web/ DESTINATION share/csv_api_server/web)
install(DIRECTORY DESTINATION share/csv_api_server/csv_data)
install(DIRECTORY DESTINATION share/csv_api_server/upload_history)

# Copy web files to build directory
file(COPY ${CMAKE_SOURCE_DIR}/web DESTINATION ${CMAKE_BINARY_DIR})

# Print build information
message(STATUS "Building CSV API Server v${PROJECT_VERSION}")
message(STATUS "C++ Standard: ${CMAKE_CXX_STANDARD}")
message(STATUS "Build Type: ${CMAKE_BUILD_TYPE}")
