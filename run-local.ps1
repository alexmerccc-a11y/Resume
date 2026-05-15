$ErrorActionPreference = 'Stop'

$root = $PSScriptRoot
$frontendRoot = Join-Path $root 'frontend'

function Resolve-CmdExecutable {
  param(
    [Parameter(Mandatory = $true)]
    [string]$CommandName
  )

  $cmdCandidate = Get-Command "$CommandName.cmd" -ErrorAction SilentlyContinue
  if ($cmdCandidate) {
    return $cmdCandidate.Source
  }

  $command = Get-Command $CommandName -ErrorAction Stop
  return $command.Source
}

function Test-HttpOk {
  param(
    [Parameter(Mandatory = $true)]
    [string]$Url
  )

  try {
    $response = Invoke-WebRequest -Uri $Url -UseBasicParsing -TimeoutSec 3
    return $response.StatusCode -ge 200 -and $response.StatusCode -lt 500
  } catch {
    return $false
  }
}

function Get-ListeningProcess {
  param(
    [Parameter(Mandatory = $true)]
    [int]$Port
  )

  $connection = Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue |
    Select-Object -First 1
  if (-not $connection) {
    return $null
  }

  try {
    return Get-Process -Id $connection.OwningProcess -ErrorAction Stop
  } catch {
    return $null
  }
}

function Start-Backend {
  $mvn = Resolve-CmdExecutable -CommandName 'mvn'
  $backendCommand = ('set SPRING_PROFILES_ACTIVE=local && cd /d "{0}" && "{1}" spring-boot:run' -f $root, $mvn)
  Start-Process cmd.exe -ArgumentList @('/k', $backendCommand) | Out-Null
  Write-Host '[run-local] backend window started.'
}

function Start-Frontend {
  $npm = Resolve-CmdExecutable -CommandName 'npm'
  $frontendCommand = ('cd /d "{0}" && "{1}" run dev' -f $frontendRoot, $npm)
  Start-Process cmd.exe -ArgumentList @('/k', $frontendCommand) | Out-Null
  Write-Host '[run-local] frontend window started.'
}

$backendProcess = Get-ListeningProcess -Port 18888
if ($backendProcess) {
  if (Test-HttpOk -Url 'http://127.0.0.1:18888/api/config') {
    Write-Host ("[run-local] backend already running on 18888 (PID={0})." -f $backendProcess.Id)
  } else {
    Write-Host ("[run-local] port 18888 is occupied by {0} (PID={1}); backend health check failed." -f $backendProcess.ProcessName, $backendProcess.Id)
  }
} else {
  Start-Backend
}

$frontendProcess = Get-ListeningProcess -Port 8888
if ($frontendProcess) {
  if (Test-HttpOk -Url 'http://127.0.0.1:8888/index.html') {
    Write-Host ("[run-local] frontend already running on 8888 (PID={0})." -f $frontendProcess.Id)
  } else {
    Write-Host ("[run-local] port 8888 is occupied by {0} (PID={1}); frontend health check failed." -f $frontendProcess.ProcessName, $frontendProcess.Id)
  }
} else {
  Start-Frontend
}
