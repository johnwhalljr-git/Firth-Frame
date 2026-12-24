param(
    [Parameter(Mandatory = $true)]
    [string]$TvIp,
    [string]$ApkPath = ".\app\build\outputs\apk\release\app-release.apk",
    [string]$PairEndpoint = ""
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path $ApkPath)) {
    Write-Error "APK not found at $ApkPath. Run .\gradlew.bat assembleRelease first."
}

if ($PairEndpoint -ne "") {
    Write-Host "Pairing with $PairEndpoint..."
    adb pair $PairEndpoint
}

Write-Host "Connecting to Sony Bravia TV at $TvIp..."
adb connect $TvIp

Write-Host "Installing Firth Frame..."
adb install -r $ApkPath

Write-Host "Activating Firth Frame as the system screensaver (Option B DreamService)..."
adb shell "settings put secure screensaver_enabled 1; settings put secure screensaver_activate_on_sleep 1; settings put secure screensaver_components com.firth.frame/.FrameDreamService; settings put secure screensaver_default_component com.firth.frame/.FrameDreamService"

Write-Host "Done! Open Firth Frame on the TV once to grant/confirm any prompts and preview."
