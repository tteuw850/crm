 . (Join-Path $PSScriptRoot 'common.ps1')
$db=& docker inspect atlantic-crm-postgres --format '{{.State.Status}} {{if .State.Health}}{{.State.Health.Status}}{{end}}' 2>$null
[pscustomobject]@{Frontend=Test-Http "http://localhost:$FrontPort";Backend=Test-Http "http://localhost:$BackPort/actuator/health";Postgres=$db}
