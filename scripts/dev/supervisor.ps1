 . (Join-Path $PSScriptRoot 'common.ps1')
$lockPath=Join-Path $State 'supervisor.lock'
$lock=[IO.File]::Open($lockPath,[IO.FileMode]::OpenOrCreate,[IO.FileAccess]::ReadWrite,[IO.FileShare]::None)
$runner=Join-Path $PSScriptRoot 'run-component.ps1'
$fail=@{frontend=0;backend=0}
$next=@{frontend=[datetime]::MinValue;backend=[datetime]::MinValue}
try {
  Assert-Ready
  $db=(& docker inspect atlantic-crm-postgres --format '{{.State.Status}}' 2>$null)
  if($db -ne 'running'){& docker start atlantic-crm-postgres | Out-Null;if($LASTEXITCODE -ne 0){throw 'PostgreSQL start failed'}}
  $ready=$false
  for($i=0;$i -lt 30;$i++){if(((& docker inspect atlantic-crm-postgres --format '{{.State.Health.Status}}' 2>$null)) -eq 'healthy'){$ready=$true;break};Start-Sleep -Seconds 2}
  if(!$ready){throw 'PostgreSQL not healthy'}
  while(!(Test-Path (Join-Path $State 'stop.request'))){
    foreach($name in @('frontend','backend')){
      $port=if($name -eq 'frontend'){$FrontPort}else{$BackPort}
      $process=Get-OwnedProcess $name
      if(!$process -and (Get-Date) -ge $next[$name]){
        if(Test-Port $port){Write-Output "Port conflict $port; no process terminated";$next[$name]=(Get-Date).AddSeconds(60);continue}
        if($name -eq 'backend'){Stop-OwnedTree 'watch-backend'}
        $fail[$name]++
        $delay=[Math]::Min(120,[Math]::Pow(2,[Math]::Min(7,$fail[$name])))
        $next[$name]=(Get-Date).AddSeconds($delay)
        Start-OwnedScript $name $runner "-Component $name" | Out-Null
      }
      if($process -and $process.StartTime -lt (Get-Date).AddMinutes(-5)){$fail[$name]=0}
    }
    if((Get-OwnedProcess 'backend') -and (Test-Http "http://localhost:$BackPort/actuator/health") -and !(Get-OwnedProcess 'watch-backend')){
      Start-OwnedScript 'watch-backend' (Join-Path $PSScriptRoot 'watch-backend.ps1') | Out-Null
    }
    # Keep recent inactive log files; never truncate a live log.
    Get-ChildItem $Logs -File | Where-Object LastWriteTime -lt (Get-Date).AddDays(-7) | Remove-Item -ErrorAction SilentlyContinue
    Start-Sleep -Seconds 5
  }
} finally {
  foreach($n in @('watch-backend','frontend','backend')){Stop-OwnedTree $n}
  $lock.Dispose()
}
