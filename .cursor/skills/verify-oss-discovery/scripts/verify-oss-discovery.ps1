#requires -Version 5.1
param(
    [Parameter(Mandatory = $true, Position = 0)]
    [ValidateSet('doctor', 'launch', 'reset', 'stop', 'dump', 'tap', 'type', 'swipe', 'screenshot', 'snapshot')]
    [string]$Command,
    [string]$Text,
    [string]$Description,
    [string]$Name = 'snapshot',
    [string]$Content,
    [int]$X1 = 0,
    [int]$Y1 = 0,
    [int]$X2 = 0,
    [int]$Y2 = 0,
    [int]$DurationMs = 300,
    [switch]$Fresh
)

$ErrorActionPreference = 'Stop'
try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch { }

$AppId = 'com.lion.ossdiscovery'
$Activity = 'com.lion.ossdiscovery/.MainActivity'
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot = Split-Path -Parent (Split-Path -Parent (Split-Path -Parent (Split-Path -Parent $ScriptDir)))
$EvidenceDir = Join-Path $RepoRoot 'verification/evidence'
$DeviceTmp = '/data/local/tmp'

function Fail([string]$Message) {
    Write-Host "ERROR: $Message"
    exit 1
}

function Find-Adb {
    $candidates = @()
    if ($env:ADB) { $candidates += $env:ADB }
    if ($env:ANDROID_SDK_ROOT) {
        $candidates += (Join-Path $env:ANDROID_SDK_ROOT 'platform-tools\adb.exe')
        $candidates += (Join-Path $env:ANDROID_SDK_ROOT 'platform-tools/adb')
    }
    if ($env:ANDROID_HOME) {
        $candidates += (Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe')
        $candidates += (Join-Path $env:ANDROID_HOME 'platform-tools/adb')
    }
    if ($env:LOCALAPPDATA) {
        $candidates += (Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe')
    }
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { $candidates += $cmd.Source }
    foreach ($c in $candidates) {
        if ($c -and (Test-Path $c)) { return $c }
    }
    return $null
}

$Adb = Find-Adb
if (-not $Adb) { Fail 'adb not found. Set %ADB% or ANDROID_SDK_ROOT.' }

function Get-TargetSerial {
    $raw = & $Adb devices 2>$null
    $devices = @()
    foreach ($line in $raw) {
        if ($line -match '^([^\s]+)\s+(device|offline|unauthorized|recovery|sideload)$') {
            $devices += [pscustomobject]@{ Serial = $Matches[1]; State = $Matches[2] }
        }
    }
    if ($env:ANDROID_SERIAL) {
        $d = $devices | Where-Object { $_.Serial -eq $env:ANDROID_SERIAL }
        if (-not $d) { Fail "ANDROID_SERIAL=$($env:ANDROID_SERIAL) is not attached. Run adb devices -l." }
        if ($d.State -ne 'device') { Fail "Device $($d.Serial) is $($d.State)." }
        return $d.Serial
    }
    $ready = @($devices | Where-Object { $_.State -eq 'device' })
    if ($ready.Count -eq 0) { Fail 'No authorized Android device. Connect via USB, unlock it, accept the USB debugging prompt, then run adb devices -l.' }
    if ($ready.Count -gt 1) { Fail "Multiple devices attached; set ANDROID_SERIAL to one of: $(($ready | ForEach-Object { $_.Serial }) -join ', ')" }
    return $ready[0].Serial
}

function Invoke-Adb {
    param([string[]]$AdbArgs)
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $out = @()
    $code = 1
    try {
        $out = & $Adb -s $Serial @AdbArgs 2>&1 | ForEach-Object { "$_" }
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prev
    }
    return [pscustomobject]@{ Out = ($out -join "`n"); Code = $code }
}

function Get-UiXml {
    $dump = Invoke-Adb @('shell', 'uiautomator', 'dump', "$DeviceTmp/oss-ui.xml")
    if ($dump.Code -ne 0 -or $dump.Out -notmatch 'dumped to') {
        throw "uiautomator dump failed: $($dump.Out)"
    }
    $local = Join-Path $env:TEMP ("oss-ui-" + [guid]::NewGuid().ToString('N') + '.xml')
    $pull = Invoke-Adb @('pull', "$DeviceTmp/oss-ui.xml", $local)
    if ($pull.Code -ne 0) { throw "adb pull failed: $($pull.Out)" }
    try {
        $rawText = [System.IO.File]::ReadAllText($local, [System.Text.Encoding]::UTF8)
        return [xml]$rawText
    } finally {
        Remove-Item $local -ErrorAction SilentlyContinue
    }
}

function Get-UiLines($Xml) {
    $lines = @()
    foreach ($n in $Xml.SelectNodes('//node')) {
        $t = $n.GetAttribute('text')
        $d = $n.GetAttribute('content-desc')
        $b = $n.GetAttribute('bounds')
        if ($t) { $lines += "text=[$t] bounds=$b" }
        if ($d) { $lines += "desc=[$d] bounds=$b" }
    }
    return $lines
}

function Get-UiTextBlob($Xml) {
    return ((Get-UiLines $Xml) -join "`n")
}

function Wait-ForTexts([string[]]$Needles, [int]$TimeoutSec = 20) {
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    do {
        $x = $null
        try { $x = Get-UiXml } catch { }
        if ($x) {
            $all = Get-UiTextBlob $x
            $missing = @($Needles | Where-Object { $all -notmatch [regex]::Escape($_) })
            if ($missing.Count -eq 0) { return $x }
        }
        Start-Sleep -Milliseconds 700
    } while ((Get-Date) -lt $deadline)
    throw "Timed out waiting for UI text: $($Needles -join ', ')"
}

function Find-Node($Xml, [string]$TextNeedle, [string]$DescNeedle) {
    if (-not $TextNeedle -and -not $DescNeedle) { return $null }
    foreach ($n in $Xml.SelectNodes('//node')) {
        $t = $n.GetAttribute('text')
        $d = $n.GetAttribute('content-desc')
        $ok = $true
        if ($TextNeedle) { $ok = $ok -and $t.Contains($TextNeedle) }
        if ($DescNeedle) { $ok = $ok -and $d.Contains($DescNeedle) }
        if ($ok) { return $n }
    }
    return $null
}

function Stop-App {
    $r = Invoke-Adb @('shell', 'am', 'force-stop', $AppId)
    if ($r.Code -ne 0) { throw "force-stop failed: $($r.Out)" }
    Invoke-Adb @('shell', 'rm', '-f', "$DeviceTmp/oss-ui.xml", "$DeviceTmp/oss-screen.png") | Out-Null
}

function Reset-App {
    Stop-App
    $check = Invoke-Adb @('shell', 'run-as', $AppId, 'ls')
    if ($check.Code -ne 0) {
        throw "run-as failed for $AppId. Reset needs a debuggable build; reinstall the debug APK. $($check.Out)"
    }
    $files = @(
        'files/datastore/user_preferences.preferences_pb',
        'databases/oss-discovery.db',
        'databases/oss-discovery.db-wal',
        'databases/oss-discovery.db-shm'
    )
    foreach ($f in $files) {
        $r = Invoke-Adb @('shell', 'run-as', $AppId, 'rm', '-f', $f)
        if ($r.Code -ne 0) { throw "reset failed for $f : $($r.Out)" }
    }
    Write-Info 'Reset app-private DataStore and Room DB (debug build).'
}

function Write-Info([string]$Message) { Write-Host $Message }

function Launch-App {
    if ($Fresh) { Reset-App }
    Stop-App
    Write-Info "Starting $Activity ..."
    $start = Invoke-Adb @('shell', 'am', 'start', '-W', '-n', $Activity)
    if ($start.Out -notmatch 'Status: ok') {
        throw "Launch failed: $($start.Out)"
    }
    $x = Wait-ForTexts @('开源发现', '精选', 'immich-app/')
    Write-Info 'Ready: Discover shows 开源发现 / 精选 / seed cards.'
    Get-UiLines $x | ForEach-Object { Write-Host "  $_" }
}

function Save-Snapshot([string]$Label) {
    if ([string]::IsNullOrWhiteSpace($Label)) { $Label = 'snapshot' }
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
    $safe = ($Label -replace '[^\w\-\.]', '_')
    New-Item -ItemType Directory -Force -Path $EvidenceDir | Out-Null
    $base = Join-Path $EvidenceDir "$stamp-$safe"
    $x = Get-UiXml
    $xmlOut = "$base.xml"
    $x.Save($xmlOut)
    $pngDev = "$DeviceTmp/oss-screen.png"
    $r = Invoke-Adb @('shell', 'screencap', '-p', $pngDev)
    if ($r.Code -ne 0) { throw "screencap failed: $($r.Out)" }
    $pngOut = "$base.png"
    $p = Invoke-Adb @('pull', $pngDev, $pngOut)
    if ($p.Code -ne 0) { throw "adb pull screenshot failed: $($p.Out)" }
    Write-Info "Evidence: $pngOut"
    Write-Info "Evidence: $xmlOut"
    Get-UiLines $x | ForEach-Object { Write-Host "  $_" }
}

function Test-InputInjection {
    $r = Invoke-Adb @('shell', 'input', 'keyevent', '0')
    if ($r.Out -match 'INJECT_EVENTS|SecurityException') {
        $line = ($r.Out -split "`n" | Where-Object { $_ -match 'SecurityException|INJECT_EVENTS' } | Select-Object -First 1)
        return [pscustomobject]@{ Ok = $false; Reason = $line }
    }
    return [pscustomobject]@{ Ok = $true; Reason = '' }
}

function Invoke-Doctor {
    $model = (Invoke-Adb @('shell', 'getprop', 'ro.product.model')).Out.Trim()
    $android = (Invoke-Adb @('shell', 'getprop', 'ro.build.version.release')).Out.Trim()
    $sdk = (Invoke-Adb @('shell', 'getprop', 'ro.build.version.sdk')).Out.Trim()
    $pkg = Invoke-Adb @('shell', 'dumpsys', 'package', $AppId)
    if ($pkg.Code -ne 0 -or $pkg.Out -notmatch 'versionName=') {
        throw "Package $AppId is not installed. Build and install the debug APK first."
    }
    $versionName = if ($pkg.Out -match 'versionName=([^\s]+)') { $Matches[1] } else { '?' }
    $versionCode = if ($pkg.Out -match '\bversionCode=(\d+)') { $Matches[1] } else { '?' }
    $runAs = Invoke-Adb @('shell', 'run-as', $AppId, 'ls')
    $resetOk = ($runAs.Code -eq 0)
    $inject = Test-InputInjection
    Write-Info "Device: serial=$Serial model=$model Android=$android (SDK $sdk)"
    Write-Info "App: $AppId installed versionName=$versionName versionCode=$versionCode"
    if ($resetOk) {
        Write-Info 'Reset: OK (debug build; run-as available)'
    } else {
        Write-Info 'Reset: UNAVAILABLE (run-as failed; -Fresh requires a debuggable build)'
    }
    if ($inject.Ok) {
        Write-Info 'Tap drive: OK'
    } else {
        Write-Info "Tap drive: BLOCKED — $($inject.Reason)"
    }
    Write-Info "Evidence dir: $EvidenceDir"
    if (-not $resetOk) { Fail 'Doctor failed: -Fresh cannot reset app data on this build.' }
    Write-Info 'Doctor: PASS'
}

$Serial = Get-TargetSerial

try {
    switch ($Command) {
        'doctor' { Invoke-Doctor }
        'launch' { Launch-App }
        'reset' { Reset-App }
        'stop' { Stop-App; Write-Info "Stopped $AppId; device scratch removed. Evidence in $EvidenceDir is untouched." }
        'dump' { $x = Get-UiXml; Get-UiLines $x | ForEach-Object { Write-Host $_ } }
        'snapshot' { Save-Snapshot $Name }
        'type' {
            if ([string]::IsNullOrEmpty($Content)) { Fail 'type requires -Content (ASCII text; spaces are sent as %s).' }
            $r = Invoke-Adb @('shell', 'input', 'text', ($Content -replace ' ', '%s'))
            if ($r.Out -match 'INJECT_EVENTS|SecurityException') {
                Fail "Text input blocked by device (INJECT_EVENTS). Enable Developer options -> USB debugging (Security settings) on Xiaomi/HyperOS, or enter the text manually. Detail: $($r.Out)"
            }
            if ($r.Code -ne 0) { Fail "input text failed: $($r.Out)" }
            Write-Info "Typed text into focused field: $Content"
        }
        'swipe' {
            if ($X1 -le 0 -or $Y1 -le 0 -or $X2 -le 0 -or $Y2 -le 0) { Fail 'swipe requires positive -X1 -Y1 -X2 -Y2 pixel coordinates.' }
            $r = Invoke-Adb @('shell', 'input', 'swipe', "$X1", "$Y1", "$X2", "$Y2", "$DurationMs")
            if ($r.Out -match 'INJECT_EVENTS|SecurityException') {
                Fail "Swipe blocked by device (INJECT_EVENTS). Enable Developer options -> USB debugging (Security settings) on Xiaomi/HyperOS, or perform the gesture manually. Detail: $($r.Out)"
            }
            if ($r.Code -ne 0) { Fail "input swipe failed: $($r.Out)" }
            Write-Info "Swiped ($X1,$Y1) -> ($X2,$Y2) in ${DurationMs}ms"
        }
        'screenshot' { Save-Snapshot $Name }
        'tap' {
            $x = Get-UiXml
            $node = Find-Node $x $Text $Description
            if (-not $node) {
                Fail "No UI node matched Text='$Text' Description='$Description'. Run the helper's dump command to inspect current handles."
            }
            $b = $node.GetAttribute('bounds')
            if ($b -notmatch '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') { Fail "Matched node has no usable bounds: $b" }
            $cx = [int]((([int]$Matches[1]) + ([int]$Matches[3])) / 2)
            $cy = [int]((([int]$Matches[2]) + ([int]$Matches[4])) / 2)
            $r = Invoke-Adb @('shell', 'input', 'tap', "$cx", "$cy")
            if ($r.Out -match 'INJECT_EVENTS|SecurityException') {
                Fail "Tap injection blocked by device (INJECT_EVENTS). Enable Developer options -> USB debugging (Security settings) on Xiaomi/HyperOS, or perform the tap manually. Detail: $($r.Out)"
            }
            if ($r.Code -ne 0) { Fail "input tap failed: $($r.Out)" }
            Write-Info "Tapped node at ($cx,$cy) bounds=$b"
        }
    }
} catch {
    Fail $_.Exception.Message
}
