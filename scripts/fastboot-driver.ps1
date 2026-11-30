<#
.SYNOPSIS
Lets Windows fastboot.exe see the Walkman's bootloader when it has a Zadig (libwdi) WinUSB
driver.

.DESCRIPTION
In fastboot the ZX507's bootloader is U-Boot's "USB download gadget" (VID 0525, PID A4A5).
Zadig binds WinUSB to it under a GUID of its own, but platform-tools' fastboot.exe only looks
for devices under Android's interface GUID, {F72FE0D4-CBCB-407D-8814-9ED673D0DD6B} (the one
Google's USB driver registers). Then "fastboot devices" stays empty while the Walkman sits
at the SONY logo.

For each fastboot interface on WinUSB (class FF, subclass 42, protocol 03) that lacks
Android's GUID, this adds it to the device's DeviceInterfaceGUIDs. It keeps the GUID that is
already there, so tools using Zadig's driver keep working. Then it restarts the device. It
needs administrator rights and asks for them. Put the Walkman in fastboot first.

To undo: delete the DeviceInterfaceGUIDs value under
HKLM\SYSTEM\CurrentControlSet\Enum\<device>\Device Parameters and replug the Walkman.

.PARAMETER CheckOnly
Show what would change, without admin rights and without changing anything.
#>
[CmdletBinding()]
param([switch]$CheckOnly, [switch]$Elevated)

$ErrorActionPreference = 'Stop'
$Android = '{F72FE0D4-CBCB-407D-8814-9ED673D0DD6B}'

function Done([int]$code) {
    if ($Elevated) { Read-Host 'Press Enter to close this window' | Out-Null }
    exit $code
}

$isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole(
    [Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $CheckOnly -and -not $isAdmin) {
    Write-Host 'Asking Windows for administrator rights...'
    $self = $MyInvocation.MyCommand.Path
    Start-Process powershell -Verb RunAs -Wait -ArgumentList @('-NoProfile', '-ExecutionPolicy', 'Bypass',
        '-File', "`"$self`"", '-Elevated')
    exit 0
}

$found = @()
foreach ($d in Get-PnpDevice -PresentOnly | Where-Object { $_.InstanceId -like 'USB\VID_*' }) {
    $compat = (Get-PnpDeviceProperty -InstanceId $d.InstanceId -KeyName DEVPKEY_Device_CompatibleIds -ErrorAction SilentlyContinue).Data
    if (-not ($compat -contains 'USB\Class_FF&SubClass_42&Prot_03')) { continue }
    $service = (Get-PnpDeviceProperty -InstanceId $d.InstanceId -KeyName DEVPKEY_Device_Service -ErrorAction SilentlyContinue).Data
    $found += $d
    $key = 'HKLM:\SYSTEM\CurrentControlSet\Enum\' + $d.InstanceId + '\Device Parameters'
    $p = Get-ItemProperty $key -ErrorAction SilentlyContinue
    $guids = @()
    if ($p -and $p.DeviceInterfaceGUIDs) { $guids += $p.DeviceInterfaceGUIDs }
    if ($p -and $p.DeviceInterfaceGUID) { $guids += $p.DeviceInterfaceGUID }
    $guids = @($guids | ForEach-Object { $_.ToUpper() } | Select-Object -Unique)
    Write-Host "$($d.FriendlyName) ($($d.InstanceId)), driver: $service"
    Write-Host "  interface GUIDs: $($guids -join ', ')"
    if ($service -ne 'WinUSB') { Write-Host '  not on WinUSB: install Google USB Driver for it instead'; continue }
    if ($guids -contains $Android) { Write-Host '  already has the Android GUID: fastboot.exe can see it'; continue }
    $new = @($guids + $Android)
    if ($CheckOnly) { Write-Host "  would set DeviceInterfaceGUIDs to: $($new -join ', ')"; continue }
    New-ItemProperty -Path $key -Name DeviceInterfaceGUIDs -PropertyType MultiString -Value $new -Force | Out-Null
    Write-Host "  DeviceInterfaceGUIDs now: $($new -join ', ')"
    pnputil /restart-device "$($d.InstanceId)" | Out-Null
    Write-Host '  restarted; "fastboot devices" should list it now' -ForegroundColor Green
}
if ($found.Count -eq 0) {
    Write-Host 'No fastboot device on USB. Put the Walkman in fastboot (adb reboot bootloader) and run this again.'
    Done 1
}
if ($CheckOnly) { Write-Host 'Check only: nothing was changed.' }
Done 0
