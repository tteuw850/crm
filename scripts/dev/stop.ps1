 . (Join-Path $PSScriptRoot 'common.ps1')
New-Item -ItemType File -Force (Join-Path $State 'stop.request') | Out-Null
for($i=0;$i -lt 15;$i++){if(!(Get-OwnedProcess 'supervisor')){break};Start-Sleep -Seconds 1}
if(Get-OwnedProcess 'supervisor'){throw 'Supervisor has not stopped; inspect logs before targeted cleanup'}
foreach($n in @('watch-backend','frontend','backend')){Stop-OwnedTree $n}
Write-Output 'Owned CRM processes stopped. Database preserved.'
