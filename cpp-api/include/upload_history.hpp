#pragma once

#include <string>
#include <vector>
#include <fstream>
#include <mutex>
#include <chrono>
#include <iomanip>
#include <sstream>
#include <json/json.h>

class UploadHistory {
private:
    std::string historyFile;
    std::mutex mutex_;

    std::string getCurrentTimestamp() {
        auto now = std::chrono::system_clock::now();
        auto time = std::chrono::system_clock::to_time_t(now);
        std::stringstream ss;
        ss << std::put_time(std::localtime(&time), "%Y-%m-%d %H:%M:%S");
        return ss.str();
    }

public:
    UploadHistory(const std::string& historyFilePath)
        : historyFile(historyFilePath) {}

    void addUpload(const std::string& filename, const std::string& username, size_t fileSize) {
        std::lock_guard<std::mutex> lock(mutex_);

        Json::Value history = loadHistory();
        Json::Value entry;

        entry["filename"] = filename;
        entry["username"] = username;
        entry["fileSize"] = static_cast<Json::Int64>(fileSize);
        entry["timestamp"] = getCurrentTimestamp();

        history.append(entry);
        saveHistory(history);
    }

    Json::Value getHistory(int limit = 100) {
        std::lock_guard<std::mutex> lock(mutex_);
        Json::Value history = loadHistory();

        if (limit > 0 && history.size() > static_cast<unsigned int>(limit)) {
            Json::Value limited(Json::arrayValue);
            int start = history.size() - limit;
            for (int i = start; i < static_cast<int>(history.size()); ++i) {
                limited.append(history[i]);
            }
            return limited;
        }

        return history;
    }

private:
    Json::Value loadHistory() {
        std::ifstream file(historyFile);
        if (!file.is_open()) {
            return Json::Value(Json::arrayValue);
        }

        Json::Value history;
        Json::CharReaderBuilder builder;
        std::string errors;

        if (!Json::parseFromStream(builder, file, &history, &errors)) {
            return Json::Value(Json::arrayValue);
        }

        file.close();
        return history;
    }

    void saveHistory(const Json::Value& history) {
        std::ofstream file(historyFile);
        if (file.is_open()) {
            Json::StreamWriterBuilder builder;
            builder["indentation"] = "  ";
            std::unique_ptr<Json::StreamWriter> writer(builder.newStreamWriter());
            writer->write(history, &file);
            file.close();
        }
    }
};
