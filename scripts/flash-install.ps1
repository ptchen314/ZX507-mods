<#
.SYNOPSIS
Flashes a ZX507 install set (make-install.sh's system.img, boot.img, vbmeta.img and
install.json) with fastboot, as docs/install.md section 4 does by hand.

.DESCRIPTION
1. Checks every file against install.json (size and sha256) before anything else.
2. Finds the Walkman: on Android with USB debugging allowed (it is rebooted to the
   bootloader), or already in fastboot. Exactly one device, or -Serial.
3. Shows the device and the plan, and asks you to type ERASE (or FLASH with -KeepData).
4. Locked bootloader: stops, unless -Unlock. Unlocking erases internal storage; the unit then
   shows only the SONY logo and does not answer for about 10 minutes.
5. Flashes the partitions install.json lists (vbmeta_b, boot_b, system_b), makes slot b
   active, erases userdata (fastboot -w, about 10 minutes) unless -KeepData, and reboots.

It never locks the bootloader: never run "fastboot flashing lock" on a unit with anything but
Sony's own images on it.

.PARAMETER Set
The install set folder. Defaults to the folder this script is in.

.PARAMETER Unlock
Unlock a locked bootloader first. Erases internal storage. Turn on Settings > Developer
options > OEM unlocking on stock before.

.PARAMETER KeepData
Skip fastboot -w. Only when the unit already runs an Android 13 build from this kit (moving
between the plain and the personal set, say). Coming from stock, Android 13 cannot use
Android 9's userdata, so do not use it then.

.PARAMETER CheckOnly
Check the files and find the device, print the plan, and stop. Nothing is rebooted or
flashed.

.EXAMPLE
powershell -ExecutionPolicy Bypass -File .\flash.ps1 -CheckOnly

.EXAMPLE
powershell -ExecutionPolicy Bypass -File .\flash.ps1 -Unlock
#>
[CmdletBinding()]
param(
    [string]$Set,
    [switch]$Unlock,
    [switch]$KeepData,
    [switch]$CheckOnly,
    [string]$Serial,
    [string]$Fastboot,
    [string]$Adb
)

$ErrorActionPreference = 'Stop'
$Partitions = @('vbmeta_b', 'boot_b', 'system_b')
# Windows PowerShell 5.1 leaves $PSScriptRoot empty in param() defaults.
$Here = Split-Path -Parent $MyInvocation.MyCommand.Path
if (-not $Set) { $Set = $Here }

function Fail([string]$why) {
    Write-Host "Stopped: $why" -ForegroundColor Red
    exit 1
}

function Find-Tool([string]$given, [string]$name) {
    if ($given) {
        if (Test-Path $given) { return (Resolve-Path $given).Path }
        Fail "no $given"
    }
    # r35.0.2 first: 37.0.3's fastboot cannot flash system_b on the Walkman (see Test-Fastboot).
    foreach ($dir in @('tools\platform-tools-windows-r35.0.2\platform-tools', 'tools\platform-tools-windows\platform-tools')) {
        foreach ($base in @((Join-Path $Set '..\walkman-zx507-main'), (Join-Path $Here '..'),
                            (Join-Path $Here '..\walkman-zx507-main'))) {
            $p = Join-Path $base "$dir\$name.exe"
            if (Test-Path $p) { return (Resolve-Path $p).Path }
        }
    }
    $cmd = Get-Command $name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    Fail "no $name.exe (give its path with -Fastboot or -Adb)"
}

# A short tool run with a time limit: fastboot can wait forever for a busy device.
function Invoke-Tool([string]$exe, [string[]]$argv, [int]$seconds = 20) {
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $exe
    $psi.Arguments = ($argv | ForEach-Object { if ($_ -match '[\s"]') { '"' + $_ + '"' } else { $_ } }) -join ' '
    $psi.UseShellExecute = $false
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.CreateNoWindow = $true
    $p = [System.Diagnostics.Process]::Start($psi)
    $out = $p.StandardOutput.ReadToEndAsync()
    $err = $p.StandardError.ReadToEndAsync()
    if (-not $p.WaitForExit($seconds * 1000)) {
        try { $p.Kill() } catch { }
        return $null
    }
    $p.WaitForExit()
    return [pscustomobject]@{ Code = $p.ExitCode; Text = $out.Result + $err.Result }
}

function Get-Var([string]$name, [int]$seconds = 20) {
    $r = Invoke-Tool $fb @('-s', $script:dev, 'getvar', $name) $seconds
    if ($null -eq $r) { $script:lastFastboot = "no answer in $seconds s"; return $null }
    $script:lastFastboot = ($r.Text -split "`r?`n" | Where-Object { $_ -match 'FAILED|error' } | Select-Object -First 1)
    $m = [regex]::Match($r.Text, '(?m)^(?:\(bootloader\)\s*)?' + [regex]::Escape($name) + ':\s*(\S*)')
    if ($m.Success) { return $m.Groups[1].Value }
    return ''
}

function Get-FastbootDevices {
    $r = Invoke-Tool $fb @('devices') 10
    if ($null -eq $r) { return @() }
    return @($r.Text -split "`r?`n" | Where-Object { $_ -match '^(\S+)\s+fastboot' } | ForEach-Object { ($_ -split '\s+')[0] })
}

function Step([string]$what, [string[]]$argv) {
    $ErrorActionPreference = 'Continue' # fastboot reports progress on stderr
    Write-Host "== $what" -ForegroundColor Cyan
    & $fb -s $script:dev @argv
    if ($LASTEXITCODE -ne 0) { Fail "fastboot $($argv -join ' ') failed (exit $LASTEXITCODE)" }
}

# 1. The files
$Set = (Resolve-Path $Set).Path
$jsonPath = Join-Path $Set 'install.json'
if (-not (Test-Path $jsonPath)) { Fail "no install.json in $Set" }
$info = Get-Content -Raw $jsonPath | ConvertFrom-Json
if ($info.kit -ne 'nw-zx500-android13') { Fail "$jsonPath is not a ZX507 install set" }
if ($info.slot -ne 'b') { Fail "install.json slot is '$($info.slot)'; the unit boots slot b" }
foreach ($e in $info.flash) {
    if ($Partitions -notcontains $e.partition) { Fail "install.json flashes $($e.partition), which this script does not" }
}
Write-Host "Install set: $Set ($($info.variant), firmware $($info.firmware))"
foreach ($prop in $info.files.PSObject.Properties) {
    $f = Join-Path $Set $prop.Name
    if (-not (Test-Path $f)) { Fail "no $f" }
    if ((Get-Item $f).Length -ne [int64]$prop.Value.bytes) { Fail "$($prop.Name) is not $($prop.Value.bytes) bytes" }
    Write-Host "  checking $($prop.Name)..." -NoNewline
    $h = (Get-FileHash -Algorithm SHA256 $f).Hash.ToLower()
    if ($h -ne $prop.Value.sha256) { Write-Host ''; Fail "$($prop.Name) does not match install.json (sha256 $h)" }
    Write-Host ' ok'
}

$fb = Find-Tool $Fastboot 'fastboot'
$adbExe = Find-Tool $Adb 'adb'

# platform-tools 37.0.3's fastboot checks, before flashing a big image, that the partition is
# static or in "super". It reads super with "fetch", which the Walkman's U-Boot does not have,
# and then crashes (std::bad_alloc) without flashing system_b. r35.0.2 has no such check.
$fbVersion = ((Invoke-Tool $fb @('--version') 10).Text -split "`r?`n")[0]
Write-Host "fastboot: $fb ($fbVersion)"
if ([IO.File]::ReadAllText($fb, [Text.Encoding]::ASCII).Contains('not a static partition, and we cannot find it in super')) {
    Fail ("this fastboot.exe cannot flash system_b on the Walkman (37.0.3 fetches a 'super' partition the " +
        "bootloader does not have, and crashes). Use platform-tools r35.0.2: unpack " +
        "https://dl.google.com/android/repository/platform-tools_r35.0.2-win.zip into " +
        "tools\platform-tools-windows-r35.0.2\ in the kit, or give -Fastboot <its fastboot.exe>.")
}

# 2. The device
$script:dev = $null
# @(): a function's one-item array comes back as a bare string, whose [0] is its first character.
$fbDevs = @(Get-FastbootDevices)
if ($Serial) { $fbDevs = @($fbDevs | Where-Object { $_ -eq $Serial }) }
if ($fbDevs.Count -gt 1) { Fail "more than one device in fastboot; give -Serial" }
if ($fbDevs.Count -eq 1) {
    $script:dev = $fbDevs[0]
    if ($script:dev.Length -lt 4) { Fail "fastboot device serial '$script:dev' looks wrong" }
    Write-Host "Walkman in fastboot: $script:dev"
} else {
    $r = Invoke-Tool $adbExe @('devices') 15
    $lines = @()
    if ($r) { $lines = @($r.Text -split "`r?`n" | Where-Object { $_ -match '^\S+\s+(device|unauthorized|offline)$' }) }
    if ($Serial) { $lines = @($lines | Where-Object { $_ -match ('^' + [regex]::Escape($Serial) + '\s') }) }
    if ($lines.Count -eq 0) { Fail "no device. Connect the Walkman with USB debugging on, or in fastboot (adb reboot bootloader)." }
    if ($lines.Count -gt 1) { Fail "more than one adb device; give -Serial" }
    $s, $state = $lines[0] -split '\s+'
    if ($state -ne 'device') { Fail "adb device $s is $state (allow USB debugging on the Walkman)" }
    $r = Invoke-Tool $adbExe @('-s', $s, 'shell', 'getprop', 'ro.product.model') 15
    if ($null -eq $r) { Fail "adb device $s does not answer" }
    $model = $r.Text.Trim()
    if ($model -notmatch 'ZX50') { Fail "adb device $s is '$model', not a NW-ZX500 series Walkman" }
    Write-Host "Walkman on Android: $s ($model)"
    if ($CheckOnly) {
        Write-Host "Check only: it would now be rebooted to the bootloader."
        Write-Host ("Plan: " + (($info.flash | ForEach-Object { "flash $($_.partition) $($_.file)" }) -join ', ') +
            ", set slot b active" + $(if ($KeepData) { '' } else { ', erase userdata (-w)' }) + ', reboot.')
        Write-Host "Nothing was changed." -ForegroundColor Green
        exit 0
    }
    Write-Host "Rebooting it to the bootloader..."
    $null = Invoke-Tool $adbExe @('-s', $s, 'reboot', 'bootloader') 30
    $deadline = (Get-Date).AddSeconds(120)
    while ((Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 3
        $fbDevs = @(Get-FastbootDevices)
        if ($fbDevs.Count -eq 1) { $script:dev = $fbDevs[0]; break }
    }
    if (-not $script:dev) {
        # The bootloader is on USB but fastboot.exe cannot see it: a WinUSB driver (Zadig's, say)
        # without Android's interface GUID. fastboot-driver.ps1 adds it.
        $android = '{F72FE0D4-CBCB-407D-8814-9ED673D0DD6B}'
        foreach ($d in Get-PnpDevice -PresentOnly | Where-Object { $_.InstanceId -like 'USB\VID_*' }) {
            $compat = (Get-PnpDeviceProperty -InstanceId $d.InstanceId -KeyName DEVPKEY_Device_CompatibleIds -ErrorAction SilentlyContinue).Data
            if (-not ($compat -contains 'USB\Class_FF&SubClass_42&Prot_03')) { continue }
            $p = Get-ItemProperty ('HKLM:\SYSTEM\CurrentControlSet\Enum\' + $d.InstanceId + '\Device Parameters') -ErrorAction SilentlyContinue
            $g = @(); if ($p) { $g = @($p.DeviceInterfaceGUIDs) + @($p.DeviceInterfaceGUID) | Where-Object { $_ } }
            if (-not (@($g | ForEach-Object { $_.ToUpper() }) -contains $android)) {
                Fail ("the Walkman is in fastboot ($($d.FriendlyName)), but its USB driver hides it from fastboot.exe. " +
                    "Run fastboot-driver.ps1 (it asks for admin rights), then this script again: it carries on from fastboot.")
            }
        }
        Fail "the Walkman did not show up in fastboot within 2 minutes"
    }
    Write-Host "Walkman in fastboot: $script:dev"
}

$product = Get-Var 'product'
$unlocked = Get-Var 'unlocked'
$slot = Get-Var 'current-slot'
Write-Host "  product: $product, unlocked: $unlocked, current slot: $slot"
if ($unlocked -ne 'yes' -and $unlocked -ne 'no') {
    $why = "cannot read the bootloader state (getvar unlocked: '$unlocked'; fastboot: $script:lastFastboot)."
    if ("$script:lastFastboot" -match '\(121\)') {
        $why += " Windows error 121: the bootloader does not take commands. Unplug the cable and plug it back in" +
            " (straight into the PC, not a hub), or hold power to restart and run this again."
    }
    Fail $why
}

$plan = @()
if ($unlocked -eq 'no') {
    if (-not $Unlock) {
        Fail ("the bootloader is locked. On stock, turn on Settings > Developer options > OEM unlocking, " +
            "then run this again with -Unlock (that erases internal storage).")
    }
    if ($KeepData) { Fail "-KeepData with a locked bootloader: unlocking erases userdata anyway" }
    $plan += 'unlock the bootloader (erases internal storage; about 10 minutes with no answer)'
}
$plan += ($info.flash | ForEach-Object { "flash $($_.partition) <- $($_.file)" })
$plan += 'make slot b active'
if (-not $KeepData) { $plan += 'erase userdata: fastboot -w (about 10 minutes)' }
$plan += 'reboot'
Write-Host "Plan:"
$plan | ForEach-Object { Write-Host "  - $_" }

if ($CheckOnly) {
    Write-Host "Check only: nothing was changed." -ForegroundColor Green
    exit 0
}

# 3. Your go-ahead
if ($KeepData) {
    Write-Host "This keeps userdata: only right if the unit already runs an Android 13 build from this kit." -ForegroundColor Yellow
    $word = 'FLASH'
} else {
    Write-Host "This ERASES the Walkman's internal storage: music, settings, everything on it." -ForegroundColor Yellow
    $word = 'ERASE'
}
$answer = Read-Host "Type $word to go on"
if ($answer -cne $word) { Fail "not confirmed; nothing was changed" }

# 4. Unlock
if ($unlocked -eq 'no') {
    Step 'unlock (confirm on the Walkman if it asks)' @('flashing', 'unlock')
    Write-Host "Waiting for the bootloader to answer again (up to 20 minutes)..."
    $deadline = (Get-Date).AddMinutes(20)
    $unlocked = $null
    while ((Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 15
        $unlocked = Get-Var 'unlocked' 20
        if ($unlocked -eq 'yes') { break }
    }
    if ($unlocked -ne 'yes') { Fail "the bootloader did not report unlocked within 20 minutes; nothing was flashed" }
    Write-Host "Unlocked."
}

# 5. Flash
foreach ($e in $info.flash) {
    Step "flash $($e.partition)" @('flash', $e.partition, (Join-Path $Set $e.file))
}
Step 'make slot b active' @('--set-active=b')
$slot = Get-Var 'current-slot'
if ($slot -ne 'b') { Fail "current slot is '$slot' after --set-active=b; not rebooting" }
if (-not $KeepData) { Step 'erase userdata (about 10 minutes)' @('-w') }
Step 'reboot' @('reboot')

Write-Host ""
Write-Host "Done. The first boot after -w takes longer than the usual 80 seconds, then the setup" -ForegroundColor Green
Write-Host "screens come up. Then docs/test-2026-11-28.md, section A on." -ForegroundColor Green
