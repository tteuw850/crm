# Validate a protected demo backup in an independent disposable PostgreSQL instance.
param([Parameter(Mandatory=$true)][string]$Backup)
$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Set-Location -LiteralPath $root
if((git branch --show-current) -ne 'dev/crm-single-chat-20261130'){throw 'Wrong branch'}
$parent=Join-Path $root 'backend\target'
$path=(Resolve-Path -LiteralPath $Backup).Path
if((Split-Path $path) -notin @($parent,(Join-Path $root '.local-demo\backups')) -or (Split-Path $path -Leaf) -notmatch '^crm-demo-backup-[a-f0-9]{12}-[0-9]{14}$'){throw 'Invalid backup location'}
$meta=Get-Content -Raw -LiteralPath (Join-Path $path 'backup.json')|ConvertFrom-Json
$dump=Join-Path $path 'demo.dump'
if($meta.tag -notmatch '^[a-f0-9]{12}$' -or (Get-FileHash -LiteralPath $dump).Hash -ne $meta.sha256){throw 'Backup integrity mismatch'}
$tag=[Guid]::NewGuid().ToString('N').Substring(0,12)
$name="crm-atlantic-restore-test-$tag";$db="crm_local_restore_test_$tag"
$previous=$env:POSTGRES_PASSWORD;$id='';$validated=$false
try{
 $env:POSTGRES_PASSWORD=[Guid]::NewGuid().ToString('N')+[Guid]::NewGuid().ToString('N')
 $id=docker run -d --rm --pull never --network none --name $name --label "com.atlantic.crm.restore-test=$tag" -e POSTGRES_USER=crm_demo -e "POSTGRES_DB=$db" -e POSTGRES_PASSWORD postgres:17-alpine
 if($LASTEXITCODE -ne 0 -or $id -notmatch '^[a-f0-9]{64}$'){throw 'Restore test container failed'}
 $env:POSTGRES_PASSWORD=$previous
 $ok=$false
 for($i=0;$i -lt 60;$i++){docker exec $name pg_isready -h 127.0.0.1 -p 5432 -U crm_demo -d $db 2>$null|Out-Null;if($LASTEXITCODE -eq 0){$ok=$true;break};Start-Sleep -Seconds 1}
 if(-not $ok){throw 'Restore test database not ready'}
 if((docker exec $name psql -U crm_demo -d $db -Atc 'select current_database()') -ne $db){throw 'Restore test database mismatch'}
 docker cp $dump ($name+':/tmp/restore.dump')
 if($LASTEXITCODE -ne 0){throw 'Copy failed'}
 docker exec $name pg_restore --exit-on-error --single-transaction --no-owner --no-privileges -U crm_demo -d $db /tmp/restore.dump
 if($LASTEXITCODE -ne 0){throw 'Restore failed'}
 $tables=@('customers','leads','opportunities','tasks','commercial_visits','aftersales_cases','commercial_campaigns','internal_notices','audit_events')
 foreach($table in $tables){
  $n=docker exec $name psql -U crm_demo -d $db -Atc "select count(*) from public.$table"
  if($LASTEXITCODE -ne 0 -or [long]$n -ne [long]$meta.counts.$table){throw "Restore count mismatch $table"}
  Write-Output "RESTORE_COUNT $table $n"
 }
 $n=docker exec $name psql -U crm_demo -d $db -Atc 'select count(*) from sessions'
 if($LASTEXITCODE -ne 0 -or $n -ne '0'){throw 'Sessions should not be restored'}
 $n=docker exec $name psql -U crm_demo -d $db -Atc "select count(*) from users u join user_roles ur on ur.user_id=u.id and ur.revoked_at is null join roles r on r.id=ur.role_id and r.active where u.status='ACTIVE' and u.email_normalized in ('master.demo@example.test','supervisor.demo@example.test','interno.demo@example.test','externo.demo@example.test')"
 if($LASTEXITCODE -ne 0 -or $n -ne '4'){throw 'Demo identities mismatch'}
 $n=docker exec $name psql -U crm_demo -d $db -Atc "select count(*) from pg_constraint where connamespace='public'::regnamespace and not convalidated"
 if($LASTEXITCODE -ne 0 -or $n -ne '0'){throw 'Unvalidated constraints'}
 $n=docker exec $name psql -U crm_demo -d $db -Atc "select count(*) from information_schema.tables where table_schema='public' and table_type='BASE TABLE'"
 if($LASTEXITCODE -ne 0 -or [int]$n -lt 10){throw 'Restored schema incomplete'}
 Write-Output "RESTORED_TABLES $n"
 $validated=$true
}finally{
 $env:POSTGRES_PASSWORD=$previous
 if($id -match '^[a-f0-9]{64}$'){
  if((docker inspect --format '{{.Id}}' $name) -ne $id){throw 'Restore test container identity mismatch'}
  docker stop $name|Out-Null
  if($LASTEXITCODE -ne 0){throw 'Restore test cleanup failed'}
  for($i=0;$i -lt 20;$i++){if(-not (docker ps -aq --filter "id=$id")){break};Start-Sleep -Milliseconds 500};if(docker ps -aq --filter "id=$id"){throw 'Restore test container remains'}
 }
}
if(-not $validated){throw 'Restore not validated'}
@{sourceTag=$meta.tag;sha256=$meta.sha256;validatedAt=(Get-Date).ToString('o');containerId=$id;sessionRows=0;cleanup='PASS';counts=$meta.counts}|ConvertTo-Json -Depth 5|Set-Content -LiteralPath (Join-Path $path 'restore-validation.json') -Encoding UTF8
Write-Output 'RESTORE_VALIDATED_AND_CLEANED'

