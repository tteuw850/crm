# Shared guards for persistent synthetic laboratory instances.
$ErrorActionPreference='Stop'
$script:root=(Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$script:homePath=Join-Path $script:root '.local-demo'
function Protect-Directory($path){
 if(-not(Test-Path -LiteralPath $path)){New-Item -ItemType Directory -Path $path|Out-Null}
 if((Get-Item -LiteralPath $path).Attributes -band [IO.FileAttributes]::ReparsePoint){throw 'Unexpected junction'}
 $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User
 $acl=New-Object System.Security.AccessControl.DirectorySecurity
 $acl.SetOwner($sid);$acl.SetAccessRuleProtection($true,$false)
 $acl.AddAccessRule((New-Object System.Security.AccessControl.FileSystemAccessRule($sid,'FullControl','ContainerInherit,ObjectInherit','None','Allow')))
 Set-Acl -LiteralPath $path -AclObject $acl
}
function Open-Instance($instance,$create){
 if((git -C $script:root branch --show-current) -ne 'dev/crm-single-chat-20261130'){throw 'Wrong branch'}
 if($instance -notmatch '^[a-z][a-z0-9-]{0,39}$' -or $instance -eq 'backups'){throw 'Invalid instance'}
 if(-not(Test-Path $script:homePath)){if(-not $create){throw 'Instance missing'};Protect-Directory $script:homePath}
 if((Get-Item $script:homePath).Attributes -band [IO.FileAttributes]::ReparsePoint){throw 'Invalid home'}
 $script:run=Join-Path $script:homePath $instance
 if(-not(Test-Path $script:run)){if(-not $create){throw 'Instance missing'};Protect-Directory $script:run}
 if((Get-Item $script:run).Attributes -band [IO.FileAttributes]::ReparsePoint){throw 'Invalid instance path'}
 return [IO.File]::Open((Join-Path $script:run 'lifecycle.lock'),'OpenOrCreate','ReadWrite','None')
}
function Save-State($s){
 $p=Join-Path $script:run 'state.json';$tmp=$p+'.tmp'
 [IO.File]::WriteAllText($tmp,($s|ConvertTo-Json -Depth 5),[Text.UTF8Encoding]::new($false))
 if(Test-Path $p){$previous=$p+".previous";[IO.File]::Replace($tmp,$p,$previous)}else{[IO.File]::Move($tmp,$p)}
}
function Read-State{
 $s=Get-Content (Join-Path $script:run 'state.json') -Raw|ConvertFrom-Json
 if($s.schema -ne 2 -or $s.tag -notmatch '^[a-f0-9]{12}$' -or $s.container -ne "crm-atlantic-demo-$($s.tag)" -or $s.volume -ne "crm-atlantic-demo-data-$($s.tag)" -or $s.db -ne "crm_local_demo_$($s.tag)" -or $s.context -notin @('desktop-linux','default') -or $s.containerId -notmatch '^[a-f0-9]{64}$'){throw 'Invalid or incomplete demo state; preserve resources'}
 return $s
}
function Dock($s,[string[]]$a){$o=& docker --context $s.context @a;if($LASTEXITCODE -ne 0){throw ('Docker failed: '+$a[0])};return $o}
function Get-Container($s){
 $v=Dock $s @('volume','inspect',$s.volume,'--format','{{json .}}')|ConvertFrom-Json
 $c=Dock $s @('inspect',$s.containerId,'--format','{{json .}}')|ConvertFrom-Json
 if($v.Name -ne $s.volume -or $v.Labels.'com.atlantic.crm.local-demo' -ne $s.tag -or $c.Id -ne $s.containerId -or $c.Name -ne ('/'+$s.container) -or $c.Config.Labels.'com.atlantic.crm.local-demo' -ne $s.tag -or $c.HostConfig.AutoRemove -or @($c.Mounts|Where-Object {$_.Name -eq $s.volume -and $_.Destination -eq '/var/lib/postgresql/data' -and $_.RW}).Count -ne 1){throw 'Demo resource identity mismatch'}
 return $c
}
function Start-Database($s){
 $c=Get-Container $s;if(-not $c.State.Running){Dock $s @('start',$s.containerId)|Out-Null}
 $ok=$false;for($i=0;$i -lt 60;$i++){if((Dock $s @('inspect','--format','{{.State.Health.Status}}',$s.containerId)) -eq 'healthy'){$ok=$true;break};Start-Sleep 1};if(-not $ok){throw 'Database unhealthy'}
 $m=Dock $s @('port',$s.containerId,'5432/tcp')
 if($m -notmatch '^127\.0\.0\.1:(\d{4,5})$' -or $Matches[1] -eq '5434'){throw 'Unsafe DB port'}
 $port=[int]$Matches[1]
 if((Dock $s @('exec',$s.containerId,'psql','-U','crm_demo','-d',$s.db,'-Atc','select current_database()')) -ne $s.db){throw 'DB identity mismatch'}
 return $port
}
function Owned-Process($idValue,$ticks){if($idValue -gt 0 -and $ticks){$p=Get-Process -Id $idValue -ErrorAction SilentlyContinue;if($p -and $p.StartTime.ToUniversalTime().Ticks.ToString() -eq $ticks){return $p}}}
function Stop-Services($s){
 $n=Owned-Process $s.frontendPid $s.frontendStarted;if($n){taskkill.exe /PID $n.Id /T /F|Out-Null;if(Owned-Process $s.frontendPid $s.frontendStarted){throw 'Frontend stop failed'}}
 $p=Owned-Process $s.backendPid $s.backendStarted
 if($p){New-Item -ItemType File -Path (Join-Path $script:run 'stop') -Force|Out-Null;for($i=0;$i -lt 25;$i++){if(-not(Owned-Process $s.backendPid $s.backendStarted)){break};Start-Sleep 1};if(Owned-Process $s.backendPid $s.backendStarted){throw 'Backend stop failed; DB preserved'}}
 $s.backendPid=0;$s.backendStarted='';$s.frontendPid=0;$s.frontendStarted='';Save-State $s
}
function Stop-Database($s){if((Get-Container $s).State.Running){Dock $s @('stop',$s.containerId)|Out-Null};Get-Container $s|Out-Null}
function Demo-Credential($file,$user,$create){
 $path=Join-Path $script:run ('credentials\'+$file+'.clixml')
 if($create){$pw='Demo-'+[guid]::NewGuid().ToString('N')+'!A7';(New-Object System.Management.Automation.PSCredential($user,(ConvertTo-SecureString $pw -AsPlainText -Force)))|Export-Clixml -LiteralPath $path}
 $c=Import-Clixml -LiteralPath $path;if($c.UserName -ne $user){throw 'Credential identity mismatch'};return $c
}
