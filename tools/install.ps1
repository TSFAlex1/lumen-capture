# Installs Lumen Capture on a Quest 3 / 3S connected by USB and opens its connection.
#   -Apk     path to the APK (default: Lumen.apk beside this script, or a local release build)
#   -Serial  which device to use when more than one is connected
param(
    [string]$Apk,
    [string]$Serial
)

$ErrorActionPreference = 'Stop'
$package = 'com.lumen.capture'

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) { $adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe' }
if (-not (Test-Path $adb)) { throw 'adb was not found. Install Android platform-tools or Meta Quest Developer Hub.' }
if (-not $Apk) {
    # Beside this script (a release download), in the project root, or freshly built.
    $Apk = 'Lumen.apk', '..\Lumen.apk', '..\app\build\outputs\apk\free\release\app-free-release.apk' |
        ForEach-Object { Join-Path $PSScriptRoot $_ } | Where-Object { Test-Path $_ } | Select-Object -First 1
}
if (-not $Apk -or -not (Test-Path $Apk)) { throw 'APK not found. Put Lumen.apk next to this script or pass -Apk <path>.' }

if (-not $Serial) {
    $devices = @(& $adb devices | Select-String "`tdevice$" | ForEach-Object { ($_.Line -split "`t")[0] })
    if ($devices.Count -eq 0) { throw 'No headset found. Plug it in, turn it on and accept the USB debugging prompt inside the headset.' }
    if ($devices.Count -gt 1) { throw "Several devices are connected ($($devices -join ', ')). Run again with -Serial <id>." }
    $Serial = $devices[0]
}

function Invoke-Adb {
    & $adb -s $Serial @args
    if ($LASTEXITCODE -ne 0) { throw "adb $($args -join ' ') failed" }
}

Write-Host "Installing on $Serial..."
Invoke-Adb install -r $Apk
Invoke-Adb shell pm grant $package android.permission.WRITE_SECURE_SETTINGS
# Android 12 and below use the older storage permission.
$sdk = [int](Invoke-Adb shell getprop ro.build.version.sdk)
$media = if ($sdk -ge 33) { 'android.permission.READ_MEDIA_VIDEO' } else { 'android.permission.READ_EXTERNAL_STORAGE' }
Invoke-Adb shell pm grant $package $media
if ($sdk -ge 33) { Invoke-Adb shell pm grant $package android.permission.READ_MEDIA_IMAGES }
# Lets the app reach the headset's own debugging service until the next restart.
Invoke-Adb tcpip 5555
Start-Sleep -Seconds 3
Invoke-Adb wait-for-device
Invoke-Adb shell am start -n "$package/.MainActivity"

Write-Host ''
Write-Host 'Done. Put the headset on. When it asks to allow debugging, tick "Always allow" and accept.'
