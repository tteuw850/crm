 . (Join-Path $PSScriptRoot 'common.ps1')
if(Get-OwnedProcess 'supervisor'){Write-Output 'Supervisor already running';return}
Assert-Ready
Remove-Item (Join-Path $State 'stop.request') -ErrorAction SilentlyContinue
$p=Start-OwnedScript 'supervisor' (Join-Path $PSScriptRoot 'supervisor.ps1')
Write-Output "Supervisor PID $($p.Id); use status.ps1 to confirm readiness."
