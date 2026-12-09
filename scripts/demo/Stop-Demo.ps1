# Stops only recorded persistent demo services; never deletes data.
param([string]$Instance='main',[switch]$KeepDatabase)
. (Join-Path $PSScriptRoot 'Demo-Persistence.ps1')
$lock=Open-Instance $Instance $false
try{$s=Read-State;Get-Container $s|Out-Null;Stop-Services $s;if(-not $KeepDatabase){Stop-Database $s};Write-Output "DEMO_STOPPED $Instance VOLUME_PRESERVED=$($s.volume)"}finally{$lock.Dispose()}