param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$AdbArgs
)
$ErrorActionPreference = 'Continue'
$adb = if ($env:ANDROID_HOME -and (Test-Path (Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'))) {
    Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
} else {
    'adb.exe'
}
$serial = $env:TV_SERIAL
if (-not $serial) {
    throw 'Set TV_SERIAL to your TV ADB address (for example, 192.168.1.50:5555).'
}

# Ensure connected to TV
& $adb connect $serial 2>$null | Out-Null

if ($AdbArgs.Count -eq 0) {
    & $adb -s $serial shell
} else {
    & $adb -s $serial @AdbArgs
}
