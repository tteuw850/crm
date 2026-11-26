param([ValidateSet('frontend','backend')][string]$Component)
. (Join-Path $PSScriptRoot 'common.ps1')
if($Component -eq 'frontend'){
  Set-Location (Join-Path $Root 'frontend')
  & corepack pnpm dev --hostname 127.0.0.1 --port $FrontPort
} else {
  Set-Location (Join-Path $Root 'backend')
  $secretFile='D:\CRM-Atlantic-Drones\.env.atlantic-db'
  $entry=Get-Content -LiteralPath $secretFile | Where-Object {$_ -match '^ATLANTIC_APP_PASSWORD='} | Select-Object -First 1
  if(!$entry){throw 'App credential missing'}
  $env:SPRING_DATASOURCE_PASSWORD=($entry -split '=',2)[1].Trim().Trim('"').Trim("'")
  $env:SPRING_DATASOURCE_URL='jdbc:postgresql://127.0.0.1:5434/crm_atlantic_drones'
  $env:SPRING_DATASOURCE_USERNAME='crm_atlantic_app'
  $env:SPRING_PROFILES_ACTIVE='dev'
  $env:SERVER_ADDRESS='127.0.0.1'
  $env:SERVER_PORT=[string]$BackPort
  $env:SPRING_FLYWAY_ENABLED='false'
  $env:SPRING_DEVTOOLS_RESTART_TRIGGER_FILE='.reloadtrigger'
  try { & .\mvnw.cmd spring-boot:run } finally {Remove-Item Env:SPRING_DATASOURCE_PASSWORD -ErrorAction SilentlyContinue}
}
if($LASTEXITCODE -ne 0){throw "Component exited with code $LASTEXITCODE"}
