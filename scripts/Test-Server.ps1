[CmdletBinding()]
param([string]$IntegrationTest)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$settings = @{}
foreach ($line in Get-Content -LiteralPath (Join-Path $root '.env')) {
    if ($line -match '^([A-Z_]+)=(.*)$') { $settings[$matches[1]] = $matches[2] }
}
if (!$settings.TEST_DB_PASSWORD) { throw 'Nustatykite TEST_DB_PASSWORD faile .env.' }
$port = if ($env:TEST_DB_PORT) { $env:TEST_DB_PORT } else { $settings.TEST_DB_PORT }
$old = @{}
foreach ($name in 'TEST_DB_URL','TEST_DB_USER','TEST_DB_PASSWORD','JAVA_TOOL_OPTIONS') {
    $old[$name] = [Environment]::GetEnvironmentVariable($name)
}
Push-Location $root
try {
    docker compose --profile test up -d --wait test-db
    if ($LASTEXITCODE -ne 0) { throw 'Testų bazė nepasileido.' }
    $env:TEST_DB_URL = "jdbc:postgresql://127.0.0.1:$port/dotask_test"
    $env:TEST_DB_USER = 'dotask_test'
    if (!$env:TEST_DB_PASSWORD) { $env:TEST_DB_PASSWORD = $settings.TEST_DB_PASSWORD }
    $env:JAVA_TOOL_OPTIONS = "$env:JAVA_TOOL_OPTIONS -Duser.timezone=UTC".Trim()
    Set-Location PsipND3
    if ($IntegrationTest) { .\mvnw.cmd "-Dit.test=$IntegrationTest" verify }
    else { .\mvnw.cmd clean verify }
    if ($LASTEXITCODE -ne 0) { throw 'Maven patikra nepraėjo.' }
} finally {
    foreach ($name in $old.Keys) { [Environment]::SetEnvironmentVariable($name, $old[$name]) }
    Pop-Location
}
