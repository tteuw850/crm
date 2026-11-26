 . (Join-Path $PSScriptRoot 'common.ps1')
Set-Location (Join-Path $Root 'backend')
function Get-SourceSignature {
  $items=Get-ChildItem src/main -Recurse -File | Where-Object { $_.Extension -in '.java','.properties','.yml','.yaml','.xml' -and $_.FullName -notmatch '[\\/]db[\\/]migration[\\/]' -and $_.Name -notmatch '^application.*\.(yml|yaml|properties)$' } | Sort-Object FullName
  return (($items | ForEach-Object {$_.FullName+':'+$_.LastWriteTimeUtc.Ticks+':'+$_.Length}) -join '|')
}
$last=Get-SourceSignature
while(!(Test-Path (Join-Path $State 'stop.request')) -and (Get-OwnedProcess 'backend')){
  Start-Sleep -Seconds 2
  $now=Get-SourceSignature
  if($now -eq $last){continue}
  Start-Sleep -Milliseconds 800
  $now=Get-SourceSignature
  $last=$now
  Write-Output "Source change detected at $(Get-Date -Format o); compiling."
  & .\mvnw.cmd -DskipTests compile
  if($LASTEXITCODE -eq 0){
    $trigger=Join-Path (Get-Location) 'target/classes/.reloadtrigger'
    [IO.File]::WriteAllText($trigger,(Get-Date -Format o))
    Write-Output 'Compile succeeded; DevTools trigger updated.'
  } else {Write-Output 'Compile failed; trigger not updated.'}
}
