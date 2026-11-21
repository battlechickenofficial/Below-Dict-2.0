# Builds Below Dict 2.0. Everything (JDK, SDK, Gradle caches, temp files) stays inside this folder on D:.
#   .\build.ps1            -> release APK for the AYN Thor (arm64)  => BelowDict2.0.apk
#   .\build.ps1 -Data      -> also rebuild the dictionary databases from _data\raw first
#   .\build.ps1 -Install   -> also install on the device connected over USB (adb)
param([switch]$Data, [switch]$Install)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root
. .\env.ps1
if ($Data) {
    $env:PYTHONDONTWRITEBYTECODE = "1"
    python -X utf8 tools\build_db.py _data\raw _data\out
}
.\gradlew.bat assembleRelease --no-daemon --console=plain
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed" }
Copy-Item app\build\outputs\apk\release\app-release.apk "$root\BelowDict2.0.apk" -Force
Write-Host "APK: $root\BelowDict2.0.apk"
if ($Install) { adb install -r "$root\BelowDict2.0.apk" }
