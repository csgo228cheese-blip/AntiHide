#requires -Version 5.1
<#
    Detached launcher for a Paper test server (default: testserver-ah, port 25622, RCON 25643).
    Actions: start | stop | status | rcon <cmd> | tail <n>
#>
param(
    [ValidateSet('start', 'stop', 'status', 'rcon', 'tail')]
    [string]$Action = 'status',
    [string]$Command = '',
    [int]$Lines = 30,
    [string]$Dir = 'C:\Projects\ServerDev\testserver-ah',
    [int]$Port = 25622,
    [int]$RconPort = 25643,
    [string]$RconPassword = 'ahtest'
)
$ErrorActionPreference = 'Stop'
$rconPy = 'C:\Projects\ServerDev\tools\ab_rcon.py'
$pidFile = Join-Path $Dir 'server.pid'

function Test-Port([int]$p) {
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $async = $client.BeginConnect('127.0.0.1', $p, $null, $null)
        if ($async.AsyncWaitHandle.WaitOne(300)) {
            $client.EndConnect($async)
            return $true
        }
        return $false
    }
    catch [System.Net.Sockets.SocketException] {
        return $false
    }
    finally {
        $client.Dispose()
    }
}

switch ($Action) {
    'start' {
        if (Test-Port $Port) { Write-Output 'ALREADY_RUNNING'; break }
        # Win32_Process.Create starts the supervisor outside this shell's job object, so the server
        # survives the command that started it. The supervisor keeps an open stdin pipe for Paper.
        $cmd = "powershell.exe -NoProfile -ExecutionPolicy Bypass -File `"C:\Projects\ServerDev\tools\ab_server.ps1`" -Action serve -ServerDir `"$Dir`" -Port $Port -RconPort $RconPort -RconPassword $RconPassword"
        $r = Invoke-CimMethod -ClassName Win32_Process -MethodName Create -Arguments @{
            CommandLine = $cmd; CurrentDirectory = $Dir
        }
        if ($r.ReturnValue -ne 0) { throw "Win32_Process.Create failed: $($r.ReturnValue)" }
        Set-Content -Path $pidFile -Value $r.ProcessId
        Write-Output ("STARTED pid={0}" -f $r.ProcessId)
    }
    'stop' {
        if (Test-Port $RconPort) {
            & python $rconPy 127.0.0.1 $RconPort $RconPassword 'stop' | Out-Null
            if ($LASTEXITCODE -ne 0) {
                Write-Output ("RCON stop failed with exit {0}; forcing" -f $LASTEXITCODE)
            }
        }
        $deadline = (Get-Date).AddSeconds(60)
        while ((Get-Date) -lt $deadline -and (Test-Port $Port)) { Start-Sleep -Milliseconds 500 }
        $forced = $false
        if (Test-Path $pidFile) {
            $processId = Get-Content $pidFile
            if (Get-CimInstance Win32_Process -Filter "ProcessId=$processId") {
                # The supervisor removes its own pid file when it exits; killing it here leaves
                # nothing for this script to clean up.
                taskkill /PID $processId /T /F | Out-Null
                $forced = $true
            }
            elseif (Test-Path $pidFile) {
                Remove-Item $pidFile -Force
            }
        }
        if (Test-Port $Port) {
            Write-Output 'FORCE_STOPPED'
        }
        elseif ($forced) {
            Write-Output 'KILLED_STALE'
        }
        else {
            Write-Output 'STOPPED'
        }
    }
    'status' {
        Write-Output ("listening={0}" -f (Test-Port $Port))
        if (Test-Path $pidFile) {
            $processId = Get-Content $pidFile
            $alive = [bool](Get-CimInstance Win32_Process -Filter "ProcessId=$processId")
            Write-Output ("pid={0} alive={1}" -f $processId, $alive)
        }
    }
    'rcon' {
        & python $rconPy 127.0.0.1 $RconPort $RconPassword $Command
        exit $LASTEXITCODE
    }
    'tail' {
        $log = Join-Path $Dir 'stdout.log'
        if (-not (Test-Path $log)) { throw "log not found: $log" }
        Get-Content $log -Tail $Lines
    }
}