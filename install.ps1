# Installs the phone APK on a connected phone and the watch APK on a connected watch.
# By default the APKs come from the latest GitHub release; -Local uses this PC's build.
param([switch]$Local)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
if ($Local) {
    $apks = @{
        phone = Join-Path $root 'phone\build\outputs\apk\debug\phone-debug.apk'
        watch = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
    }
} else {
    $downloads = Join-Path $env:TEMP 'dawnlight-release'
    New-Item -ItemType Directory -Force $downloads | Out-Null
    $apks = @{}
    foreach ($kind in 'phone', 'watch') {
        $apks[$kind] = Join-Path $downloads "dawnlight-$kind.apk"
        Invoke-WebRequest -UseBasicParsing -OutFile $apks[$kind] `
            -Uri "https://github.com/teranlong/dawnlight/releases/latest/download/dawnlight-$kind.apk"
    }
}

$serials = @(adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "\tdevice$" } | ForEach-Object { ($_ -split "\t")[0] })
if (-not $serials) { throw 'No devices. Pair the watch (see TRY-TONIGHT.md).' }

$installed = @{}
foreach ($serial in $serials) {
    $traits = adb -s $serial shell getprop ro.build.characteristics
    $kind = if ($traits -match 'watch') { 'watch' } else { 'phone' }
    if ($installed[$kind]) { continue }
    Write-Host "Installing $kind app on $serial"
    adb -s $serial install --user 0 -r $apks[$kind]
    if ($LASTEXITCODE -ne 0) { throw "Install failed on $serial" }
    $installed[$kind] = $true
}

foreach ($kind in 'phone', 'watch') {
    if (-not $installed[$kind]) { Write-Warning "No $kind found, so the $kind app was NOT installed." }
}
