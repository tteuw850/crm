param([ValidateSet('frontend','backend')][string]$Component)
. (Join-Path $PSScriptRoot 'common.ps1')
if($Component -eq 'frontend'){
  Set-Location (Join-Path $Root 'frontend')
  & corepack pnpm dev --hostname 127.0.0.1 --port $FrontPort
} else {
  Set-Location (Join-Path $Root 'backend')
  # A100 deliberately excludes datasource auto-configuration.
  $env:SPRING_PROFILES_ACTIVE='dev'
  $env:SERVER_ADDRESS='127.0.0.1'
  $env:SERVER_PORT=[string]$BackPort
  $env:SPRING_FLYWAY_ENABLED='false'
  $env:SPRING_DEVTOOLS_RESTART_TRIGGER_FILE='.reloadtrigger'
  & .\mvnw.cmd spring-boot:run
}
if($LASTEXITCODE -ne 0){throw "Component exited with code $LASTEXITCODE"}
