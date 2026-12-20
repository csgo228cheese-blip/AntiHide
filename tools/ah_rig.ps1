#requires -Version 5.1
<#
    AntiScope client rig: the shared client-rig instance pointed at testserver-ah (25622/25643).
    Requires that no other rig client is running (the shared rig allows one at a time).
#>
param(
    [ValidateSet('start', 'stop', 'rcon', 'list', 'status')]
    [string]$Action = 'status',
    [string]$Account = 'ooooomagad',
    [string]$Instance = 'ab-test',
    [string]$Command = '',
    [int]$JoinTimeoutSec = 120
)

$ErrorActionPreference = 'Stop'
. 'C:\Projects\ServerDev\tools\client-rig\rig.ps1'
. 'C:\Projects\ServerDev\tools\client-rig\SendInput.ps1'

# point every helper from rig.ps1 at the AntiScope server
$script:RigInstanceId = $Instance
$script:ServerDir = 'C:\Projects\ServerDev\testserver-ah'
$script:ServerLog = Join-Path $script:ServerDir 'stdout.log'
$script:TestServerPort = 25622
$script:TestServerAddr = '127.0.0.1:25622'
$script:RconPort = 25643
$script:RconPassword = 'ahtest'

switch ($Action) {
    'rcon' {
        Write-Output (Invoke-Rcon -Command $Command)
    }
    'list' {
        Write-Output ((Get-OnlinePlayers) -join ', ')
    }
    'status' {
        $state = Get-RigState
        $pids = @(Get-TestClientProcesses)
        Write-Output ("running pids: {0}" -f (($pids | ForEach-Object { $_.ProcessId }) -join ', '))
        if ($state) { Write-Output ("state: pid={0} window={1} server={2}" -f $state.ClientPid, $state.WindowHandle, $state.Server) }
        Write-Output ("online: {0}" -f ((Get-OnlinePlayers) -join ', '))
    }
    'stop' {
        Stop-TestClient | ConvertTo-Json -Depth 4
    }
    'start' {
        $existing = @(Get-TestClientProcesses)
        if ($existing.Count -gt 0) { throw "A rig client is already running: $($existing.ProcessId -join ', ')" }
        if (-not (Test-ServerListening)) { throw "testserver-ah is not listening on 25622" }

        $dataDir = $script:RigDataDir
        $instDir = $script:RigInstanceDir
        $qpFile = 'C:\Projects\ServerDev\tools\client-rig\shim\quickplay.txt'
        Write-TextNoBom -Path $qpFile -Text ("127.0.0.1:25622`n")

        $rigAccountsPath = Join-Path $dataDir 'accounts.json'
        $rigAccounts = Get-Content -LiteralPath $rigAccountsPath -Raw | ConvertFrom-Json
        foreach ($a in $rigAccounts.accounts) { $a | Add-Member -NotePropertyName active -NotePropertyValue ($a.profile.name -eq $Account) -Force }
        Write-TextNoBom -Path $rigAccountsPath -Text ($rigAccounts | ConvertTo-Json -Depth 8)

        $marker = Join-Path $dataDir 'live.check'
        Remove-Item -LiteralPath $marker -Force -ErrorAction SilentlyContinue
        $argString = '--dir "' + $dataDir + '" --launch ' + $script:RigInstanceId + ' --profile ' + $Account + ' --alive'
        $launcher = Start-Process -FilePath $script:PolyMcExe -ArgumentList $argString -PassThru
        Write-RigLog "launcher pid=$($launcher.Id)"

        $before = @(Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe'" | Select-Object -ExpandProperty ProcessId)
        $clientPid = 0
        $deadline = (Get-Date).AddSeconds(90)
        do {
            foreach ($p in @(Get-TestClientProcesses)) {
                if ($before -notcontains [int]$p.ProcessId) {
                    if ($before -notcontains [int]$p.ProcessId) { $clientPid = [int]$p.ProcessId }
                }
            }
            if ($clientPid) { break }
            Start-Sleep -Milliseconds 500
        } while ((Get-Date) -lt $deadline)
        if (-not $clientPid) { throw 'game process did not start' }
        Write-RigLog "game pid=$clientPid"

        $joined = $false
        $deadline = (Get-Date).AddSeconds($JoinTimeoutSec)
        do {
            try {
                $probe = Invoke-Rcon "data get entity $Account Pos"
                if ($probe -match 'following entity data') { $joined = $true; break }
            } catch { }
            Start-Sleep -Seconds 2
        } while ((Get-Date) -lt $deadline)
        Write-RigLog ("joined={0}" -f $joined)
        if (-not $joined) { throw "client did not join within $JoinTimeoutSec s" }
    }
}