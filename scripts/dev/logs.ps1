param([ValidateSet('supervisor','frontend','backend','watch-backend')][string]$Process='supervisor',[int]$Tail=80)
. (Join-Path $PSScriptRoot 'common.ps1')
Get-ChildItem $Logs -File -Filter "$Process-*.log" | Sort-Object LastWriteTime -Descending | Select-Object -First 2 | ForEach-Object {Write-Output $_.Name;Get-Content -LiteralPath $_.FullName -Tail $Tail}
