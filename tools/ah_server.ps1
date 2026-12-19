#requires -Version 5.1
<#
    Detached launcher for testserver-ah (Paper 1.21.11, port 25622, RCON 25643).
    Actions: start | stop | status | rcon <cmd> | tail <n>
#>
param(
    [ValidateSet('start', 'stop', 'status', 'rcon', 'tail')]
    [string]$Action = 'status',
    [string]$Command = '',
    [int]$Lines = 30
)
$ErrorActionPreference = 'Stop'
$dir = 'C:\Projects\ServerDev\testserver-ah'
$port = 25622
$rconPort = 25643
$rconPassword = 'ahtest'
$rconPy = 'C:\Projects\ServerDev\tools\ab_rcon.py'
$pidFile = Join-Path $dir 'server.pid'

function Test-Port([int]$p) {
    return [bool](Get-NetTCPConnection -State Listen -LocalPort $p -ErrorAction SilentlyContinue)
}

switch ($Action) {
    'start' {
        if (Test-Port $port) { Write-Output 'ALREADY_RUNNING'; break }
        $java = 'C:\Program Files\Java\jdk-25.0.5.1\bin\java.exe'
        # Win32_Process.Create starts the supervisor outside this shell's job object, so the server
        # survives the command that started it. The supervisor keeps an open stdin pipe for Paper.
        $cmd = "powershell.exe -NoProfile -ExecutionPolicy Bypass -File `"C:\Projects\ServerDev\tools\ab_server.ps1`" -Action serve -ServerDir `"$dir`" -Port $port -RconPort $rconPort -RconPassword $rconPassword"
        $r = Invoke-CimMethod -ClassName Win32_Process -MethodName Create -Arguments @{
            CommandLine = $cmd; CurrentDirectory = $dir
        }
        if ($r.ReturnValue -ne 0) { throw "Win32_Process.Create failed: $($r.ReturnValue)" }
        Set-Content -Path $pidFile -Value $r.ProcessId
        Write-Output ("STARTED pid={0}" -f $r.ProcessId)
    }
    'stop' {
        if (Test-Port $rconPort) {
            try { & python $rconPy 127.0.0.1 $rconPort $rconPassword 'stop' | Out-Null } catch { }
        }
        $deadline = (Get-Date).AddSeconds(60)
        while ((Get-Date) -lt $deadline -and (Test-Port $port)) { Start-Sleep -Milliseconds 500 }
        if (Test-Port $port) {
            if (Test-Path $pidFile) { taskkill /PID (Get-Content $pidFile) /T /F | Out-Null }
            Write-Output 'FORCE_STOPPED'
        } else { Write-Output 'STOPPED' }
        Remove-Item $pidFile -Force -ErrorAction SilentlyContinue
    }
    'status' {
        Write-Output ("listening={0}" -f (Test-Port $port))
        if (Test-Path $pidFile) {
            $proc = Get-Process -Id (Get-Content $pidFile) -ErrorAction SilentlyContinue
            Write-Output ("pid={0} alive={1}" -f (Get-Content $pidFile), [bool]$proc)
        }
    }
    'rcon' {
        & python $rconPy 127.0.0.1 $rconPort $rconPassword $Command
    }
    'tail' {
        Get-Content (Join-Path $dir 'stdout.log') -Tail $Lines -ErrorAction SilentlyContinue
    }
}