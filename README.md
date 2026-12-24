# Firth Frame

A simple, gallery-style Art Mode & system screensaver (`DreamService`) app for a **Sony Bravia XR70 (Google TV)**, with remote content/feature control and one-click OTA updates via a public GitHub repository.

## Features
- **One-Click Art Mode Now:** Launches full-screen immediately with optional **Museum Matting**, **Corner/Center Clock**, **Gentle Motion** (Ken Burns pan/zoom), and **Art Titles**.
- **System Screensaver (`FrameDreamService`):** Replaces Google TV's default Ambient Mode when the TV sits idle (via one-time ADB setup).
- **Remote Content & Options (`feed/catalog.json`):**
  - Push new family photos, art collections, and announcement banners from GitHub with **zero app update required**.
  - Toggle which options appear in her UI (`featureFlags`) or push new defaults (`defaults.configRevision`).
- **In-App & Forced OTA Updates (`appUpdate`):**
  - Set `latestVersionCode`, `apkUrl`, `sha256`, and `forceUpdate: true` in `feed/catalog.json` to automatically download a new release APK and prompt her with a single pre-focused **Install Update Now** button.

## Initial Setup
1. **Configure your GitHub repo** in `gradle.properties`:
   ```properties
   firthFrameGithubOwner=YOUR_GITHUB_USERNAME
   firthFrameGithubRepo=Firth-Frame
   ```
2. **Build the signed release APK** (using your consistent keystore so future OTA updates install in-place):
   ```powershell
   .\gradlew.bat assembleRelease testReleaseUnitTest lintRelease -PfirthSigningStore="C:\Users\johnw\.android\debug.keystore"
   ```
3. **Push this repo to your public GitHub** (`main` branch) so `feed/catalog.json` is live.
4. **Install on her Sony Bravia XR70** (on her Wi-Fi, with Developer Options → Wireless/USB Debugging enabled):
   ```powershell
   .\setup-tv.ps1 -TvIp <TV_IP_ADDRESS>
   ```
   *(On Android 13/14+ Wireless Debugging, also pass `-PairEndpoint <IP:PAIR_PORT>` on first connect.)*

## Pushing New Photos or App Updates Remotely
- **New photos / galleries / option tweaks:** Edit `feed/catalog.json` (and upload images to `feed/images/` or any public URL) and push to `main`. Her TV picks them up automatically.
- **New app version:** Bump `versionCode` and `versionName` in `app/build.gradle`, build `assembleRelease` with the **same keystore**, upload the `.apk` to a GitHub Release, and update `appUpdate` in `feed/catalog.json` (with `forceUpdate: true` if you want it to download automatically and prompt her on next open).
