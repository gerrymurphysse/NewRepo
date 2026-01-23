#include <crow_all.h>
#include <json/json.h>
#include <fstream>
#include <sstream>
#include <filesystem>
#include <base64.h>
#include "../include/token_manager.hpp"
#include "../include/csv_parser.hpp"
#include "../include/upload_history.hpp"

namespace fs = std::filesystem;

// Configuration
struct Config {
    std::string csv_directory = "./csv_data";
    std::string upload_directory = "./csv_data";
    std::string history_file = "./upload_history/history.json";
    std::string web_root = "./web";
    int port = 8443;

    // Hardcoded credentials (in production, use a database or config file)
    std::string api_username = "admin";
    std::string api_password = "admin123";
    std::string web_username = "webuser";
    std::string web_password = "webpass123";
};

// Global instances
TokenManager tokenManager;
CSVParser csvParser;
Config config;
UploadHistory uploadHistory("./upload_history/history.json");

// Helper function to decode base64
std::string decodeBase64(const std::string& encoded) {
    return base64_decode(encoded);
}

// Helper function to parse Basic Auth header
std::pair<std::string, std::string> parseBasicAuth(const std::string& authHeader) {
    if (authHeader.substr(0, 6) != "Basic ") {
        return {"", ""};
    }

    std::string encoded = authHeader.substr(6);
    std::string decoded = decodeBase64(encoded);

    size_t colonPos = decoded.find(':');
    if (colonPos == std::string::npos) {
        return {"", ""};
    }

    return {
        decoded.substr(0, colonPos),
        decoded.substr(colonPos + 1)
    };
}

// Middleware to check token
bool validateTokenMiddleware(const crow::request& req, crow::response& res) {
    auto authHeader = req.get_header_value("Authorization");

    if (authHeader.empty()) {
        res.code = 401;
        res.set_header("WWW-Authenticate", "Bearer");
        res.write("Missing Authorization header");
        res.end();
        return false;
    }

    if (authHeader.substr(0, 7) != "Bearer ") {
        res.code = 401;
        res.write("Invalid Authorization header format");
        res.end();
        return false;
    }

    std::string token = authHeader.substr(7);

    if (!tokenManager.validateToken(token)) {
        res.code = 401;
        res.write("Invalid or expired token");
        res.end();
        return false;
    }

    return true;
}

// Convert JSON to string
std::string jsonToString(const Json::Value& json) {
    Json::StreamWriterBuilder builder;
    builder["indentation"] = "  ";
    return Json::writeString(builder, json);
}

int main() {
    crow::SimpleApp app;

    // Create directories if they don't exist
    fs::create_directories(config.csv_directory);
    fs::create_directories(config.upload_directory);
    fs::create_directories("./upload_history");
    fs::create_directories(config.web_root);

    std::cout << "Starting CSV API Server..." << std::endl;
    std::cout << "CSV Directory: " << config.csv_directory << std::endl;
    std::cout << "Web Root: " << config.web_root << std::endl;

    // ==================== Authentication Endpoint ====================
    CROW_ROUTE(app, "/api/auth")
        .methods("POST"_method)
        ([](const crow::request& req) {
            auto authHeader = req.get_header_value("Authorization");

            if (authHeader.empty()) {
                return crow::response(401, "Missing Authorization header");
            }

            auto [username, password] = parseBasicAuth(authHeader);

            if (username.empty() || password.empty()) {
                return crow::response(401, "Invalid Authorization header");
            }

            // Validate credentials
            if (username != config.api_username || password != config.api_password) {
                return crow::response(401, "Invalid credentials");
            }

            // Generate token
            std::string token = tokenManager.createToken(username);

            Json::Value response;
            response["token"] = token;
            response["expires_in"] = 300;
            response["token_type"] = "Bearer";

            crow::response res(200);
            res.set_header("Content-Type", "application/json");
            res.write(jsonToString(response));
            return res;
        });

    // ==================== List CSV Files ====================
    CROW_ROUTE(app, "/api/csv/list")
        .methods("GET"_method)
        ([](const crow::request& req) {
            crow::response res;

            if (!validateTokenMiddleware(req, res)) {
                return res;
            }

            Json::Value response;
            Json::Value files(Json::arrayValue);

            try {
                for (const auto& entry : fs::directory_iterator(config.csv_directory)) {
                    if (entry.is_regular_file() && entry.path().extension() == ".csv") {
                        Json::Value fileInfo;
                        fileInfo["filename"] = entry.path().filename().string();
                        fileInfo["path"] = entry.path().string();
                        fileInfo["size"] = static_cast<Json::Int64>(fs::file_size(entry.path()));
                        files.append(fileInfo);
                    }
                }

                response["success"] = true;
                response["files"] = files;
                response["count"] = files.size();

            } catch (const std::exception& e) {
                response["success"] = false;
                response["error"] = e.what();
            }

            res.code = 200;
            res.set_header("Content-Type", "application/json");
            res.write(jsonToString(response));
            return res;
        });

    // ==================== Get CSV Data as JSON ====================
    CROW_ROUTE(app, "/api/csv/<string>")
        .methods("GET"_method)
        ([](const crow::request& req, std::string filename) {
            crow::response res;

            if (!validateTokenMiddleware(req, res)) {
                return res;
            }

            // Security: prevent directory traversal
            if (filename.find("..") != std::string::npos || filename.find("/") != std::string::npos) {
                res.code = 400;
                res.write("{\"error\": \"Invalid filename\"}");
                return res;
            }

            std::string filepath = config.csv_directory + "/" + filename;

            if (!fs::exists(filepath)) {
                res.code = 404;
                res.write("{\"error\": \"File not found\"}");
                return res;
            }

            Json::Value data = csvParser.parseCSVFile(filepath);

            res.code = 200;
            res.set_header("Content-Type", "application/json");
            res.write(jsonToString(data));
            return res;
        });

    // ==================== Upload CSV File ====================
    CROW_ROUTE(app, "/api/csv/upload")
        .methods("POST"_method)
        ([](const crow::request& req) {
            crow::response res;

            if (!validateTokenMiddleware(req, res)) {
                return res;
            }

            Json::Value response;

            try {
                // Parse multipart form data
                crow::multipart::message msg(req);

                auto file_part = msg.get_part_by_name("file");
                if (file_part.body.empty()) {
                    response["success"] = false;
                    response["error"] = "No file uploaded";
                    res.code = 400;
                    res.write(jsonToString(response));
                    return res;
                }

                std::string filename = file_part.get_header_object("Content-Disposition")
                    .params["filename"];

                // Security: sanitize filename
                if (filename.find("..") != std::string::npos || filename.find("/") != std::string::npos) {
                    response["success"] = false;
                    response["error"] = "Invalid filename";
                    res.code = 400;
                    res.write(jsonToString(response));
                    return res;
                }

                // Ensure .csv extension
                if (filename.substr(filename.length() - 4) != ".csv") {
                    filename += ".csv";
                }

                std::string filepath = config.upload_directory + "/" + filename;

                // Write file
                std::ofstream outfile(filepath, std::ios::binary);
                outfile.write(file_part.body.c_str(), file_part.body.size());
                outfile.close();

                // Get token and username
                auto authHeader = req.get_header_value("Authorization");
                std::string token = authHeader.substr(7);
                std::string username = tokenManager.getUsernameFromToken(token);

                // Add to upload history
                uploadHistory.addUpload(filename, username, file_part.body.size());

                response["success"] = true;
                response["filename"] = filename;
                response["size"] = static_cast<Json::Int64>(file_part.body.size());
                response["message"] = "File uploaded successfully";

                res.code = 200;

            } catch (const std::exception& e) {
                response["success"] = false;
                response["error"] = e.what();
                res.code = 500;
            }

            res.set_header("Content-Type", "application/json");
            res.write(jsonToString(response));
            return res;
        });

    // ==================== Get Upload History ====================
    CROW_ROUTE(app, "/api/upload/history")
        .methods("GET"_method)
        ([](const crow::request& req) {
            crow::response res;

            if (!validateTokenMiddleware(req, res)) {
                return res;
            }

            Json::Value history = uploadHistory.getHistory(100);
            Json::Value response;
            response["success"] = true;
            response["history"] = history;

            res.code = 200;
            res.set_header("Content-Type", "application/json");
            res.write(jsonToString(response));
            return res;
        });

    // ==================== Web Interface Authentication ====================
    CROW_ROUTE(app, "/web/login")
        .methods("POST"_method)
        ([](const crow::request& req) {
            auto body = crow::json::load(req.body);
            if (!body) {
                return crow::response(400, "Invalid JSON");
            }

            std::string username = body["username"].s();
            std::string password = body["password"].s();

            if (username != config.web_username || password != config.web_password) {
                return crow::response(401, "{\"success\": false, \"error\": \"Invalid credentials\"}");
            }

            std::string token = tokenManager.createToken(username);

            Json::Value response;
            response["success"] = true;
            response["token"] = token;

            crow::response res(200);
            res.set_header("Content-Type", "application/json");
            res.write(jsonToString(response));
            return res;
        });

    // ==================== Serve Static Web Files ====================
    CROW_ROUTE(app, "/")
        ([](const crow::request& req) {
            std::ifstream file(config.web_root + "/index.html");
            if (!file.is_open()) {
                return crow::response(404, "Web interface not found");
            }

            std::stringstream buffer;
            buffer << file.rdbuf();

            crow::response res(200);
            res.set_header("Content-Type", "text/html");
            res.write(buffer.str());
            return res;
        });

    CROW_ROUTE(app, "/<string>")
        ([](std::string path) {
            // Security: prevent directory traversal
            if (path.find("..") != std::string::npos) {
                return crow::response(403, "Forbidden");
            }

            std::string filepath = config.web_root + "/" + path;

            if (!fs::exists(filepath)) {
                return crow::response(404, "Not found");
            }

            std::ifstream file(filepath);
            std::stringstream buffer;
            buffer << file.rdbuf();

            crow::response res(200);

            // Set content type based on extension
            if (path.ends_with(".html")) {
                res.set_header("Content-Type", "text/html");
            } else if (path.ends_with(".css")) {
                res.set_header("Content-Type", "text/css");
            } else if (path.ends_with(".js")) {
                res.set_header("Content-Type", "application/javascript");
            } else {
                res.set_header("Content-Type", "text/plain");
            }

            res.write(buffer.str());
            return res;
        });

    // Start server
    app.port(config.port)
        //.ssl_file("./certs/server.crt", "./certs/server.key")  // Uncomment for HTTPS
        .multithreaded()
        .run();

    return 0;
}
