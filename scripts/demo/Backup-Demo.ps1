# Protected independent logical backup; services stopped before snapshot.
param([string]$Instance='main')
. (Join-Path $PSScriptRoot 'Demo-Persistence.ps1')
$lock=Open-Instance $Instance $false
try{
 $s=Read-State;if(-not $s.initialized){throw 'Incomplete demo'}
 if((Owned-Process $s.frontendPid $s.frontendStarted) -or (Owned-Process $s.backendPid $s.backendStarted)){throw 'Stop demo services before backup'}
 $started=-not (Get-Container $s).State.Running
 try{
  Start-Database $s|Out-Null
  $parent=Join-Path $script:homePath 'backups';Protect-Directory $parent
  $path=Join-Path $parent ("crm-demo-backup-"+$s.tag+"-"+(Get-Date -Format yyyyMMddHHmmss))
  if(Test-Path $path){throw 'Backup already exists'};Protect-Directory $path
  $tmp="/tmp/crm-demo-backup-$([guid]::NewGuid().ToString('N')).dump"
  try{Dock $s @('exec',$s.containerId,'pg_dump','-U','crm_demo','-d',$s.db,'--format=custom','--no-owner','--no-privileges','--exclude-table-data=public.sessions',("--file="+$tmp))|Out-Null
   Dock $s @('cp',($s.containerId+':'+$tmp),(Join-Path $path 'demo.dump'))|Out-Null
  }finally{Dock $s @('exec',$s.containerId,'rm','-f',$tmp)|Out-Null}
  $counts=[ordered]@{};foreach($t in @('customers','leads','opportunities','tasks','commercial_visits','aftersales_cases','commercial_campaigns','internal_notices','audit_events')){
   $n=Dock $s @('exec',$s.containerId,'psql','-U','crm_demo','-d',$s.db,'-Atc',"select count(*) from public.$t")
   if($n -notmatch '^\d+$'){throw 'Count failed'};$counts[$t]=[long]$n
  }
  Protect-Directory (Join-Path $path 'credentials');foreach($k in @('master','supervisor','interno','externo')){Copy-Item -LiteralPath (Join-Path $script:run ('credentials\'+$k+'.clixml')) -Destination (Join-Path $path 'credentials')}
  @{tag=$s.tag;sha256=(Get-FileHash (Join-Path $path 'demo.dump')).Hash;counts=$counts;capturedAt=(Get-Date).ToString('o');sourceVolume=$s.volume}|ConvertTo-Json -Depth 5|Set-Content -LiteralPath (Join-Path $path 'backup.json') -Encoding UTF8
  Write-Output $path
 }finally{if($started){Stop-Database $s}}
}finally{$lock.Dispose()}