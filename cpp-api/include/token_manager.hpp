#pragma once

#include <string>
#include <unordered_map>
#include <chrono>
#include <mutex>
#include <random>
#include <sstream>
#include <iomanip>

class TokenManager {
private:
    struct TokenData {
        std::string username;
        std::chrono::system_clock::time_point expiration;
    };

    std::unordered_map<std::string, TokenData> tokens;
    std::mutex mutex_;
    const int TOKEN_LIFETIME = 300; // 300 seconds

    std::string generateRandomToken() {
        std::random_device rd;
        std::mt19937 gen(rd());
        std::uniform_int_distribution<> dis(0, 255);

        std::stringstream ss;
        ss << std::hex << std::setfill('0');
        for (int i = 0; i < 32; ++i) {
            ss << std::setw(2) << dis(gen);
        }
        return ss.str();
    }

public:
    std::string createToken(const std::string& username) {
        std::lock_guard<std::mutex> lock(mutex_);

        std::string token = generateRandomToken();
        auto expiration = std::chrono::system_clock::now() +
                         std::chrono::seconds(TOKEN_LIFETIME);

        tokens[token] = {username, expiration};
        cleanExpiredTokens();

        return token;
    }

    bool validateToken(const std::string& token) {
        std::lock_guard<std::mutex> lock(mutex_);

        auto it = tokens.find(token);
        if (it == tokens.end()) {
            return false;
        }

        if (std::chrono::system_clock::now() > it->second.expiration) {
            tokens.erase(it);
            return false;
        }

        return true;
    }

    std::string getUsernameFromToken(const std::string& token) {
        std::lock_guard<std::mutex> lock(mutex_);

        auto it = tokens.find(token);
        if (it != tokens.end()) {
            return it->second.username;
        }
        return "";
    }

    void cleanExpiredTokens() {
        auto now = std::chrono::system_clock::now();
        for (auto it = tokens.begin(); it != tokens.end();) {
            if (now > it->second.expiration) {
                it = tokens.erase(it);
            } else {
                ++it;
            }
        }
    }
};
