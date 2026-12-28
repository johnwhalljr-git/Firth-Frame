# Firth Frame — agent rules

Personal Android TV art gallery & `DreamService` screensaver for a **Sony Bravia XR70 (Google TV)** (`com.firth.frame`), with remote content control and OTA updates hosted on public GitHub (`https://github.com/johnwhalljr-git/Firth-Frame`).

## Project layout
- `app/` — Java Android TV app (`MainActivity`, `ArtDisplayActivity`, `FrameDreamService`, `UploadActivity`).
- `feed/catalog.json` — Remote galleries, feature flags, defaults, and `appUpdate` OTA manifest (fetched with `?t=<timestamp>` cache-buster).
- `feed/images/` — Hosted gallery wallpapers referenced by `feed/catalog.json`.
- `releases/` — Signed release APKs (`Firth-Frame-vX.Y.Z.apk`). Keep all prior release APKs intact.
- `setup-tv.ps1` — One-time ADB install + `DreamService` activation script for her Sony Bravia.

## Build, test & lint
Always use JDK 21 (`D:\Tools\jdk-21.0.13+9`) and the original keystore (`C:\Users\johnw\.android\debug.keystore`):

```powershell
$env:JAVA_HOME = "D:\Tools\jdk-21.0.13+9"
.\gradlew.bat testReleaseUnitTest assembleRelease lintRelease -PfirthSigningStore="C:\Users\johnw\.android\debug.keystore" --no-daemon
```

Never commit or upload the keystore. Changing signing keys breaks in-place OTA updates.

## Publishing updates
- **Wallpapers / catalog / defaults only (no APK needed):** Edit `feed/catalog.json` (and add `1920x1080` JPEGs under `feed/images/`), then commit & push to `main`.
- **App code changes (OTA release):**
  1. Bump `versionCode` and `versionName` in `app/build.gradle`.
  2. Run `testReleaseUnitTest assembleRelease lintRelease` with `-PfirthSigningStore=...`.
  3. Copy `app/build/outputs/apk/release/app-release.apk` to `releases/Firth-Frame-v<versionName>.apk`.
  4. Compute lowercase SHA-256 and update `appUpdate` in `feed/catalog.json` (`latestVersionCode`, `latestVersionName`, `apkUrl`, `sha256`, `forceUpdate: true`, `releaseNotes`).
  5. Commit and push to `main`.

## Rules
- **Keep the GitHub repo public.** The TV fetches `feed/catalog.json` and APKs anonymously with no token; making it private breaks OTA updates.
- **TV memory budget:** Decode thumbnails at `480×270`, cap full-screen art at `1920×1080` (`RGB_565`), keep `art_cache` ≤ 100 MB, and release `VideoView`/`MardiGrasCarnivalView` immediately on stop.
- **UX:** Keep TV UI simple and D-pad focus-safe (update option cards in place; keep `FOCUS_BLOCK_DESCENDANTS` when `forceUpdateOverlay` is shown). Portrait photos (`aspect < 1.0`) use `FIT_CENTER` with blurred echo backdrop; landscape/square photos fill the screen edge-to-edge.
- **Current device:** Sony Bravia XR70 (`192.168.4.77` on owner's mother-in-law's Wi-Fi). Wireless debugging port changes when toggled.
