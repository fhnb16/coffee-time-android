# Run against an unlocked, idle device after downloading a signed release and its .sha256.
param(
    [Parameter(Mandatory)][string]$Serial,
    [Parameter(Mandatory)][string]$Apk,
    [string]$Adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
)
$ErrorActionPreference = 'Stop'
function Invoke-CoffeeAdb {
    $result = & $Adb -s $Serial @args
    if ($LASTEXITCODE -ne 0) { throw "ADB failed: $result" }
    return ($result -join "`n").Trim()
}
function Open-CoffeeApp {
    Invoke-CoffeeAdb shell am start -W -n ru.fhnb.coffeetime/.MainActivity | Out-Null
    Start-Sleep -Seconds 2
}
function Invoke-CoffeeButton([string]$Label) {
    $dump = Invoke-CoffeeAdb exec-out uiautomator dump /dev/tty
    $xml = [regex]::Match($dump, '(?s)<hierarchy.*?</hierarchy>').Value
    if (!$xml) { throw 'No UI hierarchy. Check the screen and unlock the device.' }
    $document = [xml]$xml
    $target = $document.SelectNodes('//node') | Where-Object { $_.'content-desc' -match $Label } | Select-Object -First 1
    if (!$target -or $target.bounds -notmatch '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$') {
        throw 'Expected Coffee Time control unavailable. Check that the session and schedules are off.'
    }
    $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
    $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
    Invoke-CoffeeAdb shell input tap $x $y | Out-Null
    Start-Sleep -Seconds 2
}

$expected = (Get-Content -LiteralPath "$Apk.sha256" -TotalCount 1).Split(' ')[0]
if ((Get-FileHash -LiteralPath $Apk -Algorithm SHA256).Hash -ne $expected) { throw 'Incorrect SHA-256' }
$old = Invoke-CoffeeAdb shell settings get system screen_off_timeout
if ($old -notmatch '^\d+$') { throw 'Cannot determine original screen timeout' }
Write-Output "Original timeout: $old ms"
if ((Invoke-CoffeeAdb install -r $Apk) -notmatch 'Success') { throw 'APK installation failed' }
Open-CoffeeApp
$started = $false
try {
    Invoke-CoffeeButton '^(Turn on|\u0412\u043a\u043b\u044e\u0447\u0438\u0442\u044c)$'
    $started = $true
    Invoke-CoffeeAdb shell settings put system screen_off_timeout 10000 | Out-Null
    Invoke-CoffeeAdb shell am start -W -a android.settings.SETTINGS | Out-Null
    Start-Sleep -Seconds 14
    $power = Invoke-CoffeeAdb shell dumpsys power
    if ($power -notmatch 'CoffeeTime:Display' -or $power -notmatch 'mWakefulness=Awake') {
        throw 'The display or Coffee Time wake lock is inactive'
    }
    Write-Output 'Display stayed awake in another app.'
} finally {
    Invoke-CoffeeAdb shell settings put system screen_off_timeout $old | Out-Null
    if ((Invoke-CoffeeAdb shell settings get system screen_off_timeout) -ne $old) {
        throw "Restore screen_off_timeout to $old manually"
    }
    if ($started) {
        Open-CoffeeApp
        Invoke-CoffeeButton '^(Turn off|\u0412\u044b\u043a\u043b\u044e\u0447\u0438\u0442\u044c)$'
        if ((Invoke-CoffeeAdb shell dumpsys power) -match 'CoffeeTime:Display') { throw 'Wake lock not released' }
    }
}
