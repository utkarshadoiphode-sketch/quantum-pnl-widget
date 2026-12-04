QUANTUM MT5 P/L WIDGET FOR SAMSUNG S26
======================================
Features:
- Native Home Screen Widget showing Current P/L & Daily Closed P/L for each account + Total
- Tap "↻" on the widget for instant live refresh
- True 1-minute auto-refresh (with Screen-ON battery saver option)
- Tap widget body to open your full /dashboard inside the app

BUILD OPTION A — Cloud Build (No Android Studio needed, ~2 mins):
1. Unzip this folder and push it to a private GitHub repository.
2. Open the "Actions" tab in GitHub -> click "Build Quantum P/L APK" -> "Run workflow".
3. Download the "QuantumPnL-S26-APK" artifact, transfer app-debug.apk to your Samsung S26, and install.

BUILD OPTION B — Local Build (Android Studio on Windows):
1. Open this unzipped folder in Android Studio.
2. Wait for Gradle Sync to complete.
3. Click Build -> Build Bundle(s) / APK(s) -> Build APK(s).
4. Copy app/build/outputs/apk/debug/app-debug.apk to your Samsung S26 and install.

SETUP ON SAMSUNG S26:
1. Open "Quantum P/L" app -> enter your Flask app.py base URL (e.g., https://your-tunnel.com or http://100.x.y.z:5000).
2. Keep "1 min" selected -> tap "Save & Refresh Widget Now".
3. Tap "1. Allow Alarms & Reminders" and toggle ON.
4. Tap "2. Set Battery to Unrestricted" and tap Allow.
5. Tap "+ Add Widget to Home Screen" (or long-press Home Screen -> Widgets -> Quantum P/L).
