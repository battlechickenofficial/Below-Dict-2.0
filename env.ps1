# Dot-source this before building:  . .\env.ps1
# Keeps every toolchain file, cache and temp dir on the D: drive.
$BD = Split-Path -Parent $MyInvocation.MyCommand.Path
$T  = Join-Path $BD "_tools"
$env:JAVA_HOME         = Join-Path $T "jdk-17.0.21.1+2"
$env:ANDROID_HOME      = Join-Path $T "android-sdk"
$env:ANDROID_SDK_ROOT  = $env:ANDROID_HOME
$env:ANDROID_USER_HOME = Join-Path $T "android-user-home"
$env:ANDROID_AVD_HOME  = Join-Path $T "android-user-home\avd"
$env:ANDROID_EMULATOR_HOME = $env:ANDROID_USER_HOME
$env:GRADLE_USER_HOME  = Join-Path $T "gradle-home"
$env:TEMP              = Join-Path $T "tmp"
$env:TMP               = $env:TEMP
# Java picks up TEMP/TMP for java.io.tmpdir on Windows; homes are redirected via the vars above.
$env:KONAN_DATA_DIR    = Join-Path $T "konan"
$env:Path = "$($env:JAVA_HOME)\bin;$($env:ANDROID_HOME)\cmdline-tools\latest\bin;$($env:ANDROID_HOME)\platform-tools;$T\gradle-8.14.3\bin;" + $env:Path
foreach ($d in @($env:ANDROID_USER_HOME, $env:GRADLE_USER_HOME, $env:TEMP, (Join-Path $T 'home'))) {
  if (-not (Test-Path $d)) { New-Item -ItemType Directory -Force $d | Out-Null }
}
$env:SKIP_JDK_VERSION_CHECK = "1"
