# Persistent laboratory, no operational connection. Explicit creation, idempotent restart.
param([string]$Instance='main',[switch]$Create,[string]$ArtifactsRoot='',[string]$RestoreFrom='')
. (Join-Path $PSScriptRoot 'Demo-Persistence.ps1')
$lock=Open-Instance $Instance $Create.IsPresent
$s=$null;$startedHere=$false;$restore=$null
$vars=@('POSTGRES_PASSWORD','CRM_DEMO_JDBC','CRM_DEMO_DB','CRM_DEMO_DB_PASSWORD','CRM_DEMO_MASTER_PASSWORD','CRM_DEMO_SUPERVISOR_PASSWORD','CRM_DEMO_INTERNAL_PASSWORD','CRM_DEMO_EXTERNAL_PASSWORD','CRM_DEMO_STOP_FILE','CRM_DEMO_RESTORED','CRM_DEMO_RESUME','CRM_BFF_BACKEND','CRM_BFF_BROWSER_ORIGIN','CRM_LOCAL_OPERATIONAL_ENABLED')
$old=@{};foreach($v in $vars){$old[$v]=[Environment]::GetEnvironmentVariable($v,'Process')}
$roles=[ordered]@{master=@('master.demo@example.test','MASTER','MASTER');supervisor=@('supervisor.demo@example.test','SUPERVISOR','SUPERVISOR');interno=@('interno.demo@example.test','SELLER_INTERNAL','INTERNAL');externo=@('externo.demo@example.test','SELLER_EXTERNAL','EXTERNAL')}
try{
 $fresh=-not(Test-Path (Join-Path $script:run 'state.json'))
 if($fresh){
  if(-not $Create){throw 'Explicit -Create required'}
  $art=if($ArtifactsRoot){(Resolve-Path $ArtifactsRoot).Path}else{$script:root}
  if($art -ne $script:root -and -not $art.StartsWith((Join-Path $script:root 'backend\target\qa-'),[StringComparison]::OrdinalIgnoreCase) -and $art -ne (Join-Path $script:homePath 'runtime')){throw 'Invalid artifact root'}
  if($RestoreFrom){
   $path=(Resolve-Path -LiteralPath $RestoreFrom).Path
   if((Split-Path $path) -notin @((Join-Path $script:root 'backend\target'),(Join-Path $script:homePath 'backups')) -or (Split-Path $path -Leaf) -notmatch '^crm-demo-backup-[a-f0-9]{12}-[0-9]{14}$' -or ((Get-Item $path).Attributes -band [IO.FileAttributes]::ReparsePoint)){throw 'Invalid backup location'}
   $meta=Get-Content (Join-Path $path 'backup.json') -Raw|ConvertFrom-Json
   $proof=Get-Content (Join-Path $path 'restore-validation.json') -Raw|ConvertFrom-Json
   if($meta.tag -notmatch '^[a-f0-9]{12}$' -or (Get-FileHash -LiteralPath (Join-Path $path 'demo.dump')).Hash -ne $meta.sha256 -or $proof.sourceTag -ne $meta.tag -or $proof.sha256 -ne $meta.sha256 -or $proof.cleanup -ne 'PASS' -or $proof.sessionRows -ne 0){throw 'Verified backup required'}
   $restore=@{path=$path;meta=$meta}
  }
  $ctx=docker context show;if($LASTEXITCODE -ne 0 -or $ctx -notin @('default','desktop-linux')){throw 'Local Docker required'}
  $tag=[guid]::NewGuid().ToString('N').Substring(0,12)
  $s=[pscustomobject]@{schema=2;tag=$tag;context=$ctx;container="crm-atlantic-demo-$tag";volume="crm-atlantic-demo-data-$tag";db="crm_local_demo_$tag";containerId='';initialized=$false;artifacts=$art;backendPid=0;backendStarted='';frontendPid=0;frontendStarted='';restoredFrom=if($restore){$restore.path}else{''}}
 }else{
  $s=Read-State
  if($Create -or $ArtifactsRoot -or $RestoreFrom){throw 'Cannot recreate existing instance'}
  if(-not $s.initialized){throw 'Incomplete instance; inspect without deleting data'}
  $c=Get-Container $s
  $p=Owned-Process $s.backendPid $s.backendStarted;$n=Owned-Process $s.frontendPid $s.frontendStarted
  if($p -and $n){
   if($c.State.Health.Status -ne 'healthy' -or (Invoke-RestMethod 'http://127.0.0.1:8181/actuator/health' -TimeoutSec 5).status -ne 'UP' -or -not (Invoke-RestMethod 'http://localhost:3000/api/v1/auth/csrf' -TimeoutSec 5).csrfToken){throw 'Existing services unhealthy'}
   Write-Output 'DEMO_ALREADY_RUNNING';return
  };if($p -or $n){throw 'Partial services; stop recorded instance first'}
 }
 if(Get-NetTCPConnection -State Listen -LocalPort 3000,8181 -ErrorAction SilentlyContinue){throw 'Demo ports occupied; no process stopped'}
 $backend=Join-Path $s.artifacts 'backend';$frontend=Join-Path $s.artifacts 'frontend'
 if(-not(Test-Path (Join-Path $frontend '.next\BUILD_ID')) -or -not(Test-Path (Join-Path $backend 'target\test-classes\com\atlantic\crm\security\LocalCommercialDemo.class'))){throw 'Validated build required'}
 if($s.artifacts -eq (Join-Path $script:homePath 'runtime')){
  $cp=Get-Content -Raw -LiteralPath (Join-Path $backend 'runtime-classpath.txt')
 }else{
  [xml]$xml=Get-Content -Raw (Join-Path $backend 'target\surefire-reports\TEST-com.atlantic.crm.security.CommercialHttpPostgresTest.xml')
  $cp=($xml.testsuite.properties.property|Where-Object name -eq 'java.class.path').value
 }
 if(-not $cp -or -not $cp.StartsWith((Join-Path $backend 'target\test-classes')+';') -or ($cp -split ';'|Where-Object {$_ -and -not(Test-Path $_)})){throw 'Local test classpath mismatch'}
 if($fresh){
  Save-State $s;Protect-Directory (Join-Path $script:run 'credentials')
  foreach($k in $roles.Keys){
   if($restore){
    $src=Join-Path $restore.path ('credentials\'+$k+'.clixml')
    $credential=Import-Clixml -LiteralPath $src
    if($credential.UserName -ne $roles[$k][0]){throw 'Backup credential identity mismatch'}
    $credential|Export-Clixml -LiteralPath (Join-Path $script:run ('credentials\'+$k+'.clixml'))
   }else{Demo-Credential $k $roles[$k][0] $true|Out-Null}
  }
  Demo-Credential 'database' 'crm_demo' $true|Out-Null
  if((Dock $s @('volume','ls','--format','{{.Name}}')) -contains $s.volume -or (Dock $s @('ps','-a','--format','{{.Names}}')) -contains $s.container){throw 'Resource collision'}
  if((Dock $s @('volume','create','--label',("com.atlantic.crm.local-demo="+$s.tag),$s.volume)) -ne $s.volume){throw 'Volume creation failed'}
  $env:POSTGRES_PASSWORD=(Demo-Credential 'database' 'crm_demo' $false).GetNetworkCredential().Password
  $id=Dock $s @('run','-d','--pull','never','--name',$s.container,'--label',("com.atlantic.crm.local-demo="+$s.tag),'--mount',("type=volume,source="+$s.volume+",target=/var/lib/postgresql/data"),'-p','127.0.0.1::5432','-e','POSTGRES_USER=crm_demo','-e',("POSTGRES_DB="+$s.db),'-e','POSTGRES_PASSWORD','--health-cmd',("pg_isready -h 127.0.0.1 -U crm_demo -d "+$s.db),'--health-interval','2s','--health-timeout','3s','--health-retries','30','postgres:17-alpine')
  if($id -notmatch '^[a-f0-9]{64}$'){throw 'Container creation failed'}
  $s.containerId=$id;Save-State $s;$env:POSTGRES_PASSWORD=$old['POSTGRES_PASSWORD']
 }
 $startedHere=$true;$dbPort=Start-Database $s
 if($fresh -and $restore){
  $count=Dock $s @('exec',$s.containerId,'psql','-U','crm_demo','-d',$s.db,'-Atc',"select count(*) from information_schema.tables where table_schema='public'")
  if($count -ne '0'){throw 'Restore requires empty new database'}
  Dock $s @('cp',(Join-Path $restore.path 'demo.dump'),($s.containerId+':/tmp/crm-restore.dump'))|Out-Null
  try{
   Dock $s @('exec',$s.containerId,'pg_restore','--exit-on-error','--single-transaction','--no-owner','--no-privileges','-U','crm_demo','-d',$s.db,'/tmp/crm-restore.dump')|Out-Null
  }finally{Dock $s @('exec',$s.containerId,'rm','-f','/tmp/crm-restore.dump')|Out-Null}
  foreach($t in @('customers','leads','opportunities','tasks','commercial_visits','aftersales_cases','commercial_campaigns','internal_notices','audit_events')){
   $n=Dock $s @('exec',$s.containerId,'psql','-U','crm_demo','-d',$s.db,'-Atc',"select count(*) from public.$t")
   if($n -notmatch '^\d+$' -or [long]$n -ne [long]$restore.meta.counts.$t){throw "Restore count mismatch $t"}
   Write-Output "DEMO_RESTORED_COUNT $t $n"
  }
  if((Dock $s @('exec',$s.containerId,'psql','-U','crm_demo','-d',$s.db,'-Atc','select count(*) from sessions')) -ne '0'){throw 'Restore sessions not empty'}
 }
 foreach($file in @('stop','ready.txt')){$f=Join-Path $script:run $file;if(Test-Path $f){Remove-Item -LiteralPath $f}}
 $env:CRM_LOCAL_OPERATIONAL_ENABLED='false'
 $env:CRM_DEMO_JDBC="jdbc:postgresql://127.0.0.1:$dbPort/$($s.db)";$env:CRM_DEMO_DB=$s.db;$env:CRM_DEMO_DB_PASSWORD=(Demo-Credential 'database' 'crm_demo' $false).GetNetworkCredential().Password
 foreach($k in $roles.Keys){[Environment]::SetEnvironmentVariable('CRM_DEMO_'+$roles[$k][2]+'_PASSWORD',(Demo-Credential $k $roles[$k][0] $false).GetNetworkCredential().Password,'Process')}
 $env:CRM_DEMO_RESTORED=if($fresh -and -not $restore){'false'}else{'true'};$env:CRM_DEMO_RESUME=if($fresh){'false'}else{'true'};$env:CRM_DEMO_STOP_FILE=Join-Path $script:run 'stop'
 $arg=Join-Path $script:run 'java.args'
 [IO.File]::WriteAllLines($arg,[string[]]@('-Dspring.devtools.restart.enabled=false','-cp',('"'+$cp.Replace('\','/')+'"'),'com.atlantic.crm.security.LocalCommercialDemo'),[Text.UTF8Encoding]::new($false))
 $p=Start-Process -FilePath (Get-Command java.exe).Source -ArgumentList ('@"'+$arg+'"') -WorkingDirectory $backend -RedirectStandardOutput (Join-Path $script:run 'backend.log') -RedirectStandardError (Join-Path $script:run 'backend.err.log') -WindowStyle Hidden -PassThru
 $s.backendPid=$p.Id;$s.backendStarted=$p.StartTime.ToUniversalTime().Ticks.ToString();Save-State $s
 foreach($v in $vars|Where-Object {$_ -like 'CRM_DEMO_*'}){[Environment]::SetEnvironmentVariable($v,$old[$v],'Process')}
 $ok=$false;for($i=0;$i -lt 120;$i++){$p.Refresh();if($p.HasExited){throw 'Backend exited; inspect protected log'};if(Test-Path (Join-Path $script:run 'ready.txt')){$ok=$true;break};Start-Sleep 1};if(-not $ok){throw 'Backend timeout'}
 if((Invoke-RestMethod 'http://127.0.0.1:8181/actuator/health' -TimeoutSec 5).status -ne 'UP'){throw 'Backend health failed'}
 $origin='http://localhost:3000';$env:CRM_BFF_BACKEND='http://127.0.0.1:8181';$env:CRM_BFF_BROWSER_ORIGIN=$origin
 $n=Start-Process -FilePath (Get-Command node.exe).Source -ArgumentList @('node_modules/next/dist/bin/next','start','-H','127.0.0.1','-p','3000') -WorkingDirectory $frontend -RedirectStandardOutput (Join-Path $script:run 'frontend.log') -RedirectStandardError (Join-Path $script:run 'frontend.err.log') -WindowStyle Hidden -PassThru
 $s.frontendPid=$n.Id;$s.frontendStarted=$n.StartTime.ToUniversalTime().Ticks.ToString();Save-State $s
 $ok=$false;for($i=0;$i -lt 60;$i++){try{$n.Refresh();if($n.HasExited){break};if((Invoke-RestMethod "$origin/api/v1/auth/csrf" -TimeoutSec 3).csrfToken){$ok=$true;break}}catch{};Start-Sleep 1};if(-not $ok){throw 'Frontend timeout'}
 foreach($k in $roles.Keys){
  $a=$roles[$k];$credential=Demo-Credential $k $a[0] $false;$csrf=Invoke-RestMethod "$origin/api/v1/auth/csrf" -SessionVariable session -TimeoutSec 10
  $r=Invoke-WebRequest "$origin/api/v1/auth/login" -UseBasicParsing -Method POST -WebSession $session -ContentType 'application/json' -Headers @{Origin=$origin;'X-CSRF-Token'=$csrf.csrfToken} -Body (@{email=$a[0];password=$credential.GetNetworkCredential().Password}|ConvertTo-Json -Compress) -TimeoutSec 20
  $me=Invoke-RestMethod "$origin/api/v1/auth/me" -WebSession $session -TimeoutSec 10
  if($r.StatusCode -ne 200 -or $me.roleCode -ne $a[1] -or $me.email -ne $a[0]){throw 'Demo identity mismatch'}
  $customers=Invoke-RestMethod "$origin/api/v1/customers" -WebSession $session -TimeoutSec 10
  if($customers.items|Where-Object {($a[1] -eq 'SUPERVISOR' -and $_.teamId -notin $me.teamIds) -or ($a[1] -in 'SELLER_INTERNAL','SELLER_EXTERNAL' -and ($_.ownerUserId -ne $me.id -or $_.teamId -notin $me.teamIds))}){throw 'Portfolio scope violation'}
  $csrf=Invoke-RestMethod "$origin/api/v1/auth/csrf" -WebSession $session -TimeoutSec 10
  $r=Invoke-WebRequest "$origin/api/v1/auth/logout" -UseBasicParsing -Method POST -WebSession $session -Headers @{Origin=$origin;'X-CSRF-Token'=$csrf.csrfToken} -TimeoutSec 10
  if($r.StatusCode -ne 204){throw 'Logout failed'};Write-Output "PROFILE_OK $($a[1])"
 }
 $listeners=@(Get-NetTCPConnection -State Listen -LocalPort 3000,8181);if($listeners.Count -lt 2 -or ($listeners|Where-Object LocalAddress -ne '127.0.0.1')){throw 'Unexpected listener'}
 $s.initialized=$true;Save-State $s;Write-Output "DEMO_READY $Instance $origin/login VOLUME=$($s.volume)"
}catch{if($startedHere -and $s.containerId){try{Stop-Services $s;Stop-Database $s}catch{Write-Output 'Cleanup requires inspection; data preserved'}};throw}
finally{foreach($v in $vars){[Environment]::SetEnvironmentVariable($v,$old[$v],'Process')};$lock.Dispose()}
