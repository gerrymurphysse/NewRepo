# CSV API Server

A high-performance C++ API server that serves CSV file contents as JSON with token-based authentication and a mobile-friendly web interface.

## Features

### API Features
- **HTTPS Basic Authentication**: Obtain access tokens using HTTP Basic Auth
- **Token-Based Security**: 300-second token expiration for enhanced security
- **CSV to JSON Conversion**: Automatically parse and serve CSV files as JSON
- **File Upload**: Upload CSV files via API with multipart form data
- **Upload History**: Track all file uploads with timestamps and user information

### Web Interface Features
- **Secure Login**: Separate authentication for web interface access
- **File Upload Page**: Drag-and-drop CSV file upload with progress indication
- **Upload History**: View complete upload history with search and filtering
- **Mobile Responsive**: Fully optimized for mobile devices (phones and tablets)
- **Modern UI**: Clean, intuitive interface with gradient design

## Architecture

### Technology Stack
- **Language**: C++20
- **HTTP Server**: Crow C++ Framework
- **JSON Processing**: JsonCpp
- **Authentication**: OpenSSL for HTTPS and token generation
- **Build System**: CMake

### Project Structure
```
cpp-api/
├── src/
│   └── main.cpp              # Main server implementation
├── include/
│   ├── token_manager.hpp     # Token management with expiration
│   ├── csv_parser.hpp        # CSV parsing and JSON conversion
│   └── upload_history.hpp    # Upload history tracking
├── web/
│   ├── index.html            # Login page
│   ├── upload.html           # File upload interface
│   ├── history.html          # Upload history viewer
│   ├── styles.css            # Mobile-responsive styles
│   └── app.js                # Client-side JavaScript
├── csv_data/                 # CSV file storage directory
├── upload_history/           # Upload history JSON storage
├── certs/                    # SSL certificates (for HTTPS)
└── CMakeLists.txt           # Build configuration
```

## Installation

### Prerequisites
- C++20 compatible compiler (GCC 10+, Clang 11+, MSVC 2019+)
- CMake 3.15 or higher
- OpenSSL development libraries
- JsonCpp library
- Crow C++ Framework (header-only)

### Ubuntu/Debian
```bash
sudo apt-get update
sudo apt-get install -y build-essential cmake libssl-dev libjsoncpp-dev git
```

### Installing Crow Framework
```bash
cd cpp-api/external
git clone https://github.com/CrowCpp/Crow.git
```

Or download the single-header file:
```bash
mkdir -p external
wget https://raw.githubusercontent.com/CrowCpp/Crow/master/include/crow_all.h -O external/crow_all.h
```

### Base64 Library
Download cpp-base64:
```bash
cd cpp-api/external
git clone https://github.com/ReneNyffenegger/cpp-base64.git
```

## Building

```bash
cd cpp-api
mkdir build
cd build
cmake ..
make
```

## Configuration

### Default Credentials

**API Authentication:**
- Username: `admin`
- Password: `admin123`

**Web Interface:**
- Username: `webuser`
- Password: `webpass123`

### Configuration Options
Edit `src/main.cpp` to modify:
- Port number (default: 8443)
- CSV directory path
- Upload directory path
- Token expiration time (default: 300 seconds)
- User credentials

### HTTPS Setup (Optional but Recommended)

Generate self-signed certificates:
```bash
cd certs
openssl req -x509 -newkey rsa:4096 -keyout server.key -out server.crt -days 365 -nodes
```

Uncomment the SSL line in `src/main.cpp`:
```cpp
app.port(config.port)
    .ssl_file("./certs/server.crt", "./certs/server.key")  // Uncomment this
    .multithreaded()
    .run();
```

## Running the Server

```bash
./build/csv_api_server
```

The server will start on port 8443 (or your configured port).

## API Usage

### 1. Obtain Authentication Token

**Request:**
```bash
curl -X POST http://localhost:8443/api/auth \
  -H "Authorization: Basic $(echo -n 'admin:admin123' | base64)"
```

**Response:**
```json
{
  "token": "a1b2c3d4e5f6...",
  "expires_in": 300,
  "token_type": "Bearer"
}
```

### 2. List CSV Files

**Request:**
```bash
curl -X GET http://localhost:8443/api/csv/list \
  -H "Authorization: Bearer YOUR_TOKEN"
```

**Response:**
```json
{
  "success": true,
  "files": [
    {
      "filename": "data.csv",
      "path": "./csv_data/data.csv",
      "size": 1024
    }
  ],
  "count": 1
}
```

### 3. Get CSV Data as JSON

**Request:**
```bash
curl -X GET http://localhost:8443/api/csv/data.csv \
  -H "Authorization: Bearer YOUR_TOKEN"
```

**Response:**
```json
{
  "success": true,
  "data": [
    {
      "name": "John Doe",
      "age": 30,
      "email": "john@example.com"
    },
    {
      "name": "Jane Smith",
      "age": 25,
      "email": "jane@example.com"
    }
  ],
  "count": 2
}
```

### 4. Upload CSV File

**Request:**
```bash
curl -X POST http://localhost:8443/api/csv/upload \
  -H "Authorization: Bearer YOUR_TOKEN" \
  -F "file=@/path/to/your/file.csv"
```

**Response:**
```json
{
  "success": true,
  "filename": "file.csv",
  "size": 2048,
  "message": "File uploaded successfully"
}
```

### 5. Get Upload History

**Request:**
```bash
curl -X GET http://localhost:8443/api/upload/history \
  -H "Authorization: Bearer YOUR_TOKEN"
```

**Response:**
```json
{
  "success": true,
  "history": [
    {
      "filename": "data.csv",
      "username": "admin",
      "fileSize": 2048,
      "timestamp": "2026-01-23 12:34:56"
    }
  ]
}
```

## Web Interface Usage

1. **Access the Web Interface**
   - Navigate to `http://localhost:8443/` in your browser
   - You'll see the login page

2. **Login**
   - Enter credentials (webuser / webpass123)
   - Click Login

3. **Upload Files**
   - After login, you'll be on the upload page
   - Click "Choose a CSV file..." or drag and drop
   - Select your CSV file
   - Click "Upload File"

4. **View History**
   - Click "History" in the navigation
   - View all uploaded files with details
   - Auto-refreshes every 30 seconds

5. **Mobile Access**
   - The interface is fully responsive
   - Works on phones and tablets
   - Touch-friendly interface

## Security Considerations

### Production Deployment Checklist
- [ ] Change default credentials
- [ ] Enable HTTPS with valid SSL certificates
- [ ] Use environment variables for secrets
- [ ] Implement rate limiting
- [ ] Add input validation and sanitization
- [ ] Set up proper logging
- [ ] Configure firewall rules
- [ ] Use a reverse proxy (nginx/Apache)
- [ ] Implement CORS policies
- [ ] Add database for user management
- [ ] Enable audit logging

### Token Security
- Tokens expire after 300 seconds (5 minutes)
- Expired tokens are automatically cleaned up
- Each token is uniquely generated using secure random
- Tokens are validated on every API request

### File Upload Security
- Filename sanitization prevents directory traversal
- Only .csv files are processed
- File size limits should be implemented in production
- Uploaded files are stored in a dedicated directory

## Testing

### Test CSV File
Create a sample CSV file for testing:

```csv
name,age,email,city
John Doe,30,john@example.com,New York
Jane Smith,25,jane@example.com,Los Angeles
Bob Johnson,35,bob@example.com,Chicago
```

Save as `test_data.csv` in the `csv_data/` directory.

### API Test Script (Bash)
```bash
#!/bin/bash

# Get token
TOKEN=$(curl -s -X POST http://localhost:8443/api/auth \
  -H "Authorization: Basic $(echo -n 'admin:admin123' | base64)" \
  | jq -r '.token')

echo "Token: $TOKEN"

# List files
curl -s http://localhost:8443/api/csv/list \
  -H "Authorization: Bearer $TOKEN" | jq

# Get CSV data
curl -s http://localhost:8443/api/csv/test_data.csv \
  -H "Authorization: Bearer $TOKEN" | jq
```

## Troubleshooting

### Common Issues

**Port already in use:**
```
Error: Address already in use
```
Solution: Change the port in configuration or kill the process using the port.

**Missing dependencies:**
```
Error: Cannot find jsoncpp
```
Solution: Install JsonCpp library: `sudo apt-get install libjsoncpp-dev`

**Permission denied:**
```
Error: Permission denied when creating directories
```
Solution: Run with appropriate permissions or change directory paths.

**Token expired:**
```
401 Unauthorized: Invalid or expired token
```
Solution: Obtain a new token using the `/api/auth` endpoint.

## Performance

- **Concurrent Requests**: Multithreaded server handles multiple requests simultaneously
- **Token Cleanup**: Automatic cleanup of expired tokens to prevent memory leaks
- **File Streaming**: Efficient CSV parsing without loading entire file in memory
- **Caching**: Implement caching for frequently accessed CSV files (optional enhancement)

## Future Enhancements

- [ ] Database integration for user management
- [ ] CSV file validation and error reporting
- [ ] Advanced CSV filtering and querying
- [ ] Export to multiple formats (XML, Excel)
- [ ] WebSocket support for real-time updates
- [ ] Admin dashboard with statistics
- [ ] Bulk file operations
- [ ] API versioning
- [ ] Rate limiting per user
- [ ] OAuth2 integration

## License

This project is provided as-is for educational and commercial use.

## Support

For issues, questions, or contributions:
- Create an issue in the repository
- Submit a pull request
- Contact the development team

## Credits

Built with:
- [Crow C++ Framework](https://crowcpp.org/)
- [JsonCpp](https://github.com/open-source-parsers/jsoncpp)
- [OpenSSL](https://www.openssl.org/)
- [cpp-base64](https://github.com/ReneNyffenegger/cpp-base64)

---

**Version:** 1.0.0
**Last Updated:** January 2026
