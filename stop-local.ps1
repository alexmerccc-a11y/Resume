$ErrorActionPreference = 'Stop'

function Stop-ListeningProcess {
  param(
    [Parameter(Mandatory = $true)]
    [int]$Port,
    [Parameter(Mandatory = $true)]
    [string]$Label
  )

  $connections = Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue
  if (-not $connections) {
    Write-Host ("[stop-local] {0} is not running on port {1}." -f $Label, $Port)
    return
  }

  $pids = $connections | Select-Object -ExpandProperty OwningProcess -Unique
  foreach ($procId in $pids) {
    try {
      $process = Get-Process -Id $procId -ErrorAction Stop
      Stop-Process -Id $procId -Force -ErrorAction Stop
      Write-Host ("[stop-local] stopped {0} on port {1} (PID={2}, process={3})." -f $Label, $Port, $procId, $process.ProcessName)
    } catch {
      Write-Host ("[stop-local] failed to stop process on port {0} (PID={1}): {2}" -f $Port, $procId, $_.Exception.Message)
    }
  }
}

Stop-ListeningProcess -Port 18888 -Label 'backend'
Stop-ListeningProcess -Port 8888 -Label 'frontend'
