$ErrorActionPreference = 'Stop'
$Root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$State = Join-Path $Root '.local-dev'
$Logs = Join-Path $State 'logs'
New-Item -ItemType Directory -Force $State,$Logs | Out-Null
$FrontPort=3000
$BackPort=8081
$DbPort=5434
function Get-OwnedProcess([string]$Name) {
  $pfile=Join-Path $State "$Name.json"
  if (!(Test-Path $pfile)) {return}
  try {$rec=Get-Content -Raw $pfile | ConvertFrom-Json; $p=Get-Process -Id $rec.pid -ErrorAction Stop
    if ($p.StartTime.ToUniversalTime().Ticks.ToString() -eq [string]$rec.ticks) {return $p}
  } catch {}
}
function Save-OwnedProcess([string]$Name,$Process) {
  $record=@{pid=$Process.Id;ticks=$Process.StartTime.ToUniversalTime().Ticks.ToString();name=$Name}
  $record | ConvertTo-Json | Set-Content -Encoding UTF8 (Join-Path $State "$Name.json")
}
function Test-Port([int]$Port) {
  return [bool](Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue)
}
function Test-Http([string]$Url) {
  try { return ((Invoke-WebRequest -UseBasicParsing -TimeoutSec 3 -Uri $Url).StatusCode -eq 200) } catch {return $false}
}
function Start-OwnedScript([string]$Name,[string]$Script,[string]$Extra='') {
  if(Get-OwnedProcess $Name){throw "Process already registered: $Name"}
  $stamp=Get-Date -Format 'yyyyMMdd-HHmmss-fff'
  $arg='-NoProfile -NonInteractive -ExecutionPolicy Bypass -File "'+$Script+'" '+$Extra
  $proc=Start-Process -FilePath 'powershell.exe' -ArgumentList $arg -WorkingDirectory $Root -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $Logs "$Name-$stamp.out.log") -RedirectStandardError (Join-Path $Logs "$Name-$stamp.err.log")
  Save-OwnedProcess $Name $proc
  return $proc
}
function Stop-OwnedTree([string]$Name) {
  $proc=Get-OwnedProcess $Name
  if($proc){& taskkill.exe /PID $proc.Id /T /F | Out-Null; if($LASTEXITCODE -ne 0){throw "Could not stop owned process: $Name"}}
  Remove-Item (Join-Path $State "$Name.json") -ErrorAction SilentlyContinue
}
function Assert-Ready {
  if(!(Test-Path (Join-Path $Root 'backend/mvnw.cmd'))){throw 'Backend not integrated'}
  if(!(Test-Path (Join-Path $Root 'frontend/pnpm-lock.yaml'))){throw 'Independent frontend lockfile missing'}
  $modules=Get-Item (Join-Path $Root 'frontend/node_modules') -ErrorAction Stop
  if($modules.LinkType -eq 'Junction'){throw 'Frontend still uses reference junction'}
  if(Test-Port $FrontPort){throw "Frontend port $FrontPort occupied"}
  if(Test-Port $BackPort){throw "Backend port $BackPort occupied"}
  if(!(Test-Path 'D:\CRM-Atlantic-Drones\.env.atlantic-db')){throw 'Authorized local DB credential file missing'}
}
