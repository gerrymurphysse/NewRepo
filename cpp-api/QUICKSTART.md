# Quick Start Guide

Get your CSV API Server up and running in minutes!

## 🚀 Installation (3 steps)

### Step 1: Setup Dependencies
```bash
cd cpp-api
./setup.sh
```

### Step 2: Build the Server
```bash
./build.sh
```

### Step 3: Run the Server
```bash
./run.sh
```

That's it! Your server is now running on `http://localhost:8443`

## 📱 Access the Web Interface

1. Open your browser and navigate to: `http://localhost:8443`
2. Login with default credentials:
   - **Username:** `webuser`
   - **Password:** `webpass123`
3. Upload CSV files and view history

## 🔧 Test the API

Run the automated test script:
```bash
./test_api.sh
```

Or manually test with curl:

### Get Authentication Token
```bash
TOKEN=$(curl -s -X POST http://localhost:8443/api/auth \
  -H "Authorization: Basic $(echo -n 'admin:admin123' | base64)" \
  | jq -r '.token')

echo "Your token: $TOKEN"
```

### List CSV Files
```bash
curl -X GET http://localhost:8443/api/csv/list \
  -H "Authorization: Bearer $TOKEN" | jq
```

### Get CSV as JSON
```bash
curl -X GET http://localhost:8443/api/csv/sample.csv \
  -H "Authorization: Bearer $TOKEN" | jq
```

### Upload a CSV File
```bash
curl -X POST http://localhost:8443/api/csv/upload \
  -H "Authorization: Bearer $TOKEN" \
  -F "file=@/path/to/your/file.csv" | jq
```

## 📝 Default Credentials

### API Authentication
- **Username:** `admin`
- **Password:** `admin123`

### Web Interface
- **Username:** `webuser`
- **Password:** `webpass123`

## 🔒 Enable HTTPS (Optional)

Generate SSL certificates:
```bash
cd certs
openssl req -x509 -newkey rsa:4096 -keyout server.key -out server.crt -days 365 -nodes
```

Then uncomment the SSL line in `src/main.cpp` and rebuild:
```cpp
app.port(config.port)
    .ssl_file("./certs/server.crt", "./certs/server.key")  // Uncomment this
    .multithreaded()
    .run();
```

## 📦 Sample CSV File

A sample CSV file is included at `csv_data/sample.csv`:

```csv
name,age,email,city,country,occupation
John Doe,30,john.doe@example.com,New York,USA,Software Engineer
Jane Smith,25,jane.smith@example.com,Los Angeles,USA,Designer
...
```

## 🎯 Common Tasks

### Add More CSV Files
Just copy your CSV files to the `csv_data/` directory:
```bash
cp /path/to/your/data.csv cpp-api/csv_data/
```

### Change Port Number
Edit `src/main.cpp` and modify the port configuration:
```cpp
int port = 8443;  // Change to your desired port
```

### Change Credentials
Edit `src/main.cpp` and update the credentials:
```cpp
std::string api_username = "admin";
std::string api_password = "admin123";
std::string web_username = "webuser";
std::string web_password = "webpass123";
```

Then rebuild:
```bash
./build.sh
```

## 🌐 Mobile Access

The web interface is fully responsive and works great on mobile devices:
- Open `http://localhost:8443` on your phone's browser
- If the server is on your local network, use your computer's IP address:
  - Find your IP: `hostname -I | awk '{print $1}'`
  - Access from phone: `http://YOUR_IP:8443`

## 📊 API Endpoints Summary

| Method | Endpoint | Description | Auth Required |
|--------|----------|-------------|---------------|
| POST | `/api/auth` | Get auth token | Basic Auth |
| GET | `/api/csv/list` | List all CSV files | Bearer Token |
| GET | `/api/csv/<filename>` | Get CSV as JSON | Bearer Token |
| POST | `/api/csv/upload` | Upload CSV file | Bearer Token |
| GET | `/api/upload/history` | Get upload history | Bearer Token |
| POST | `/web/login` | Web login | JSON body |
| GET | `/` | Web interface | None |

## ⚠️ Important Notes

1. **Token Expiration:** Tokens expire after 5 minutes (300 seconds)
2. **Security:** Change default credentials before production use
3. **File Types:** Only CSV files are accepted for upload
4. **Directory Traversal:** Filenames with `..` or `/` are rejected for security

## 🐛 Troubleshooting

### Server won't start - Port in use
```bash
# Check what's using the port
sudo lsof -i :8443

# Kill the process or change the port in config
```

### Build fails - Missing dependencies
```bash
# Run setup again
./setup.sh

# Or install manually (Ubuntu/Debian)
sudo apt-get install build-essential cmake libssl-dev libjsoncpp-dev
```

### Can't access from mobile
```bash
# Make sure firewall allows the port
sudo ufw allow 8443/tcp

# Use your computer's IP address
hostname -I
```

## 📚 Next Steps

- Read the full [README.md](README.md) for detailed documentation
- Implement custom authentication with a database
- Add SSL/TLS for production deployment
- Set up a reverse proxy (nginx/Apache)
- Implement rate limiting

## 💡 Tips

- Use `jq` for pretty JSON output in terminal
- Monitor server logs for debugging
- Test API endpoints before integrating
- Keep tokens secure and never commit them to version control

---

**Need help?** Check the [README.md](README.md) for comprehensive documentation!
