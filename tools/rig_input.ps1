#requires -Version 5.1
<#
    Focuses the Minecraft window of a process, optionally clicks at absolute screen coordinates and
    optionally sends a key. Used by the AntiScope live validation runs.
#>
param(
    [Parameter(Mandatory)][int]$ProcessId,
    [string]$Key = '',
    [int]$X = -1,
    [int]$Y = -1,
    [string]$Screenshot = ''
)
$ErrorActionPreference = 'Stop'
. 'C:\Projects\ServerDev\tools\client-rig\SendInput.ps1'
Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class AhCursor {
    [DllImport("user32.dll")] public static extern bool SetCursorPos(int X, int Y);
}
'@
$w = Get-RigWindows -ProcessId $ProcessId | Where-Object { $_.Title -like 'Minecraft*' } | Select-Object -First 1
if (-not $w) { throw "no Minecraft window for pid $ProcessId" }
Set-RigTargetWindow -Handle $w.Handle
[void][RigNative]::ForceForeground($w.Handle)
Start-Sleep -Milliseconds 500
if ($X -ge 0 -and $Y -ge 0) {
    [void][AhCursor]::SetCursorPos($X, $Y)
    Start-Sleep -Milliseconds 250
    Click-Mouse -Button left
    Start-Sleep -Milliseconds 300
}
if ($Key) {
    Send-Key -Key $Key
    Start-Sleep -Milliseconds 300
}
if ($Screenshot) {
    Save-WindowScreenshot -Path $Screenshot -Handle $w.Handle | Out-Null
}