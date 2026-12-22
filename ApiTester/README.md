# API Tester

An Android app (12 and later) for sending HTTP requests to API endpoints. It is laid out for
foldables: request and response sit side by side on the inner screen, and in tabs on the cover screen.

- GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS
- Query parameters, headers, JSON, text and form bodies
- Bearer, Basic and API key authorization
- Variables such as `{{baseUrl}}`, usable in every part of a request
- cURL import and export
- Optional, per request: accept untrusted certificates
- Saved requests, and a history of the last 100

Requests, including any tokens in them, are stored unencrypted in the app's private storage and are
left out of Android backups. Plain `http://` and user-installed CA certificates are allowed.

## Build

Needs JDK 21 and the Android SDK (platform 36).

    ./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
    ./gradlew testDebugUnitTest    # screenshots go to app/build/screenshots
