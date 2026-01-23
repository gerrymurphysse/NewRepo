#!/bin/bash

# API Testing Script for CSV API Server

echo "================================"
echo "CSV API Server - API Test Script"
echo "================================"
echo ""

# Configuration
HOST="localhost:8443"
API_USER="admin"
API_PASS="admin123"

# Colors for output
GREEN='\033[0;32m'
RED='\033[0;31m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

# Function to print test results
print_result() {
    if [ $1 -eq 0 ]; then
        echo -e "${GREEN}✓ $2${NC}"
    else
        echo -e "${RED}✗ $2${NC}"
    fi
}

# Function to test endpoint
test_endpoint() {
    local method=$1
    local endpoint=$2
    local headers=$3
    local data=$4

    if [ -n "$data" ]; then
        response=$(curl -s -w "\n%{http_code}" -X $method "http://$HOST$endpoint" $headers -d "$data")
    else
        response=$(curl -s -w "\n%{http_code}" -X $method "http://$HOST$endpoint" $headers)
    fi

    http_code=$(echo "$response" | tail -n1)
    body=$(echo "$response" | sed '$d')

    echo "$body"
    return $http_code
}

echo "Testing API endpoints..."
echo ""

# Test 1: Get authentication token
echo -e "${YELLOW}[1] Testing authentication...${NC}"
AUTH_HEADER="Authorization: Basic $(echo -n "$API_USER:$API_PASS" | base64)"
TOKEN_RESPONSE=$(curl -s -X POST "http://$HOST/api/auth" -H "$AUTH_HEADER")
TOKEN=$(echo $TOKEN_RESPONSE | grep -o '"token":"[^"]*"' | cut -d'"' -f4)

if [ -n "$TOKEN" ]; then
    print_result 0 "Authentication successful"
    echo "Token: ${TOKEN:0:20}..."
else
    print_result 1 "Authentication failed"
    echo "Response: $TOKEN_RESPONSE"
    exit 1
fi
echo ""

# Test 2: List CSV files
echo -e "${YELLOW}[2] Testing CSV file listing...${NC}"
LIST_RESPONSE=$(curl -s -X GET "http://$HOST/api/csv/list" -H "Authorization: Bearer $TOKEN")
echo "$LIST_RESPONSE" | jq '.' 2>/dev/null || echo "$LIST_RESPONSE"

if echo "$LIST_RESPONSE" | grep -q '"success":true'; then
    print_result 0 "CSV file listing successful"
else
    print_result 1 "CSV file listing failed"
fi
echo ""

# Test 3: Get CSV data as JSON
echo -e "${YELLOW}[3] Testing CSV to JSON conversion...${NC}"
CSV_RESPONSE=$(curl -s -X GET "http://$HOST/api/csv/sample.csv" -H "Authorization: Bearer $TOKEN")
echo "$CSV_RESPONSE" | jq '.' 2>/dev/null || echo "$CSV_RESPONSE"

if echo "$CSV_RESPONSE" | grep -q '"success":true'; then
    print_result 0 "CSV to JSON conversion successful"
else
    print_result 1 "CSV to JSON conversion failed"
fi
echo ""

# Test 4: Upload history
echo -e "${YELLOW}[4] Testing upload history...${NC}"
HISTORY_RESPONSE=$(curl -s -X GET "http://$HOST/api/upload/history" -H "Authorization: Bearer $TOKEN")
echo "$HISTORY_RESPONSE" | jq '.' 2>/dev/null || echo "$HISTORY_RESPONSE"

if echo "$HISTORY_RESPONSE" | grep -q '"success":true'; then
    print_result 0 "Upload history retrieval successful"
else
    print_result 1 "Upload history retrieval failed"
fi
echo ""

# Test 5: Test with invalid token
echo -e "${YELLOW}[5] Testing invalid token (should fail)...${NC}"
INVALID_RESPONSE=$(curl -s -w "%{http_code}" -X GET "http://$HOST/api/csv/list" -H "Authorization: Bearer invalid_token_123")
HTTP_CODE=$(echo "$INVALID_RESPONSE" | tail -c 4)

if [ "$HTTP_CODE" = "401" ]; then
    print_result 0 "Invalid token correctly rejected"
else
    print_result 1 "Invalid token not rejected (HTTP $HTTP_CODE)"
fi
echo ""

# Test 6: Test without token
echo -e "${YELLOW}[6] Testing request without token (should fail)...${NC}"
NO_TOKEN_RESPONSE=$(curl -s -w "%{http_code}" -X GET "http://$HOST/api/csv/list")
HTTP_CODE=$(echo "$NO_TOKEN_RESPONSE" | tail -c 4)

if [ "$HTTP_CODE" = "401" ]; then
    print_result 0 "Request without token correctly rejected"
else
    print_result 1 "Request without token not rejected (HTTP $HTTP_CODE)"
fi
echo ""

# Test 7: File upload test (if test file exists)
if [ -f "csv_data/sample.csv" ]; then
    echo -e "${YELLOW}[7] Testing file upload...${NC}"
    UPLOAD_RESPONSE=$(curl -s -X POST "http://$HOST/api/csv/upload" \
        -H "Authorization: Bearer $TOKEN" \
        -F "file=@csv_data/sample.csv")

    echo "$UPLOAD_RESPONSE" | jq '.' 2>/dev/null || echo "$UPLOAD_RESPONSE"

    if echo "$UPLOAD_RESPONSE" | grep -q '"success":true'; then
        print_result 0 "File upload successful"
    else
        print_result 1 "File upload failed"
    fi
    echo ""
fi

echo "================================"
echo "API Testing Complete"
echo "================================"
echo ""
echo "To test the web interface:"
echo "  1. Open http://$HOST/ in your browser"
echo "  2. Login with: webuser / webpass123"
echo ""
