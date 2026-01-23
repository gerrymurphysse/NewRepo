#pragma once

#include <string>
#include <vector>
#include <fstream>
#include <sstream>
#include <json/json.h>

class CSVParser {
private:
    std::vector<std::string> parseCSVLine(const std::string& line) {
        std::vector<std::string> fields;
        std::string field;
        bool inQuotes = false;

        for (size_t i = 0; i < line.length(); ++i) {
            char c = line[i];

            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line[i + 1] == '"') {
                    field += '"';
                    ++i;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == ',' && !inQuotes) {
                fields.push_back(field);
                field.clear();
            } else {
                field += c;
            }
        }
        fields.push_back(field);
        return fields;
    }

    std::string trim(const std::string& str) {
        size_t first = str.find_first_not_of(" \t\r\n");
        if (first == std::string::npos) return "";
        size_t last = str.find_last_not_of(" \t\r\n");
        return str.substr(first, (last - first + 1));
    }

public:
    Json::Value parseCSVFile(const std::string& filepath) {
        Json::Value result;
        std::ifstream file(filepath);

        if (!file.is_open()) {
            result["error"] = "Failed to open file";
            return result;
        }

        std::string line;
        std::vector<std::string> headers;

        // Read header
        if (std::getline(file, line)) {
            headers = parseCSVLine(line);
            for (auto& header : headers) {
                header = trim(header);
            }
        }

        if (headers.empty()) {
            result["error"] = "No headers found";
            return result;
        }

        Json::Value data(Json::arrayValue);
        int rowIndex = 0;

        // Read data rows
        while (std::getline(file, line)) {
            if (line.empty()) continue;

            std::vector<std::string> fields = parseCSVLine(line);
            Json::Value row;

            for (size_t i = 0; i < headers.size() && i < fields.size(); ++i) {
                std::string value = trim(fields[i]);

                // Try to parse as number
                try {
                    if (value.find('.') != std::string::npos) {
                        row[headers[i]] = std::stod(value);
                    } else if (!value.empty() && (value[0] == '-' || std::isdigit(value[0]))) {
                        row[headers[i]] = std::stoll(value);
                    } else {
                        row[headers[i]] = value;
                    }
                } catch (...) {
                    row[headers[i]] = value;
                }
            }

            data[rowIndex++] = row;
        }

        result["success"] = true;
        result["data"] = data;
        result["count"] = rowIndex;

        file.close();
        return result;
    }

    std::vector<std::string> listCSVFiles(const std::string& directory) {
        std::vector<std::string> csvFiles;
        // This is a simple implementation; you might want to use <filesystem> for C++17
        // or boost::filesystem for better directory traversal
        return csvFiles;
    }
};
