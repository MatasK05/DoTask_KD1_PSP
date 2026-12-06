[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$path = Join-Path $root '.env'
if (Test-Path -LiteralPath $path) { throw 'Failas .env jau yra. Jo reikšmės išsaugotos.' }
$random = [Security.Cryptography.RandomNumberGenerator]::Create()
try {
    $lines = foreach ($line in Get-Content -LiteralPath (Join-Path $root '.env.example')) {
        if ($line -match '^(DB_PASSWORD|JWT_SECRET|DEMO_PASSWORD|TEST_DB_PASSWORD)=$') {
            $bytes = New-Object byte[] 32
            $random.GetBytes($bytes)
            $line + [Convert]::ToBase64String($bytes)
        } else { $line }
    }
    [IO.File]::WriteAllLines($path, [string[]]$lines, [Text.UTF8Encoding]::new($false))
} finally { $random.Dispose() }
Write-Host 'Paruošta .env. Demonstracinių paskyrų slaptažodis yra DEMO_PASSWORD eilutėje.'
