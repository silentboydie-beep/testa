# RemoteCam MVP

Starter project: Android camera app + Node.js web dashboard.

## Included
- Visible Android camera preview and recording indicator.
- Web dashboard with Start/Stop requests.
- WebSocket connection while the Android app is open.
- Local MP4 recording followed by upload to the server.
- Uploaded video list in the dashboard.

This MVP intentionally records only while the Android app is visibly open and the user has granted camera/microphone permissions. It does not hide recording or bypass Android privacy indicators.

## Requirements
- Node.js 20+
- Android Studio and Android SDK
- Android phone and computer on the same Wi-Fi for initial testing

## Server
```bash
cd server
npm install
npm start
```
Open http://localhost:3000 on your computer.

## Android
1. Find your computer's LAN IP, e.g. 192.168.1.20.
2. Replace `192.168.1.20` in `MainActivity.kt` with that IP.
3. Open the `android` folder in Android Studio, sync Gradle, and run on a phone.
4. Grant camera and microphone permissions and keep the app open.
5. Open the dashboard, select the phone ID, and test Start/Stop.

## Production checklist
Deploy behind HTTPS/WSS; add authentication, device pairing, access controls, upload limits, encrypted storage, and retention/deletion settings. Do not expose this development server directly to the public internet.

## Build APK without Android Studio (GitHub Actions)
1. Upload this project to a GitHub repository.
2. Open the repository's **Actions** tab.
3. Run **Build Android APK** using **Run workflow** (or push a change under `android/`).
4. When the workflow finishes, open its run and download the `RemoteCam-debug-apk` artifact.
5. Extract the ZIP artifact and install `app-debug.apk` on the phone.

The workflow builds a debug APK, not a signed Play Store release. Configure the server address in `MainActivity.kt` before use.
