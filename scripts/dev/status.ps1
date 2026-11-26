 . (Join-Path $PSScriptRoot 'common.ps1')
foreach($n in @('supervisor','frontend','backend','watch-backend')){$p=Get-OwnedProcess $n;Write-Output "$n PID=$($p.Id)"}
& (Join-Path $PSScriptRoot 'healthcheck.ps1')
