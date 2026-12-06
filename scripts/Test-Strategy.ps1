[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$base = '8c4454bb32fdf56057be6ab39ddd0b38cdfc4e62'
$source = 'PsipND2Prototype/src/main/java/lt/dotask'
$core = 'SchedulingService','PlanningCalendar','TimeWindow','PlanResultValidator','TaskComparators' |
    ForEach-Object { "$source/domain/$_.java" }
$wiring = "$source/DoTaskApplication.java","$source/SchedulingConfiguration.java",
    'PsipND2Prototype/src/test/java/lt/dotask/SchedulingConfigurationTest.java'
$previous = $env:GIT_INDEX_FILE
$tempIndex = Join-Path ([IO.Path]::GetTempPath()) ("dotask-index-" + [guid]::NewGuid())
Push-Location $root
try {
    $env:GIT_INDEX_FILE = $tempIndex
    git read-tree $base
    if ($LASTEXITCODE) { throw 'Pradinė Git revizija nerasta.' }
    git apply --cached --whitespace=nowarn docs/irodymai/strategija.patch
    if ($LASTEXITCODE) { throw 'Eksperimento diff nepritaikytas laikinam indeksui.' }
    git diff --cached --exit-code $base -- $core
    if ($LASTEXITCODE) { throw 'Rikiavimo bandymas pakeitė algoritmo failus.' }
    git diff --cached --stat $base -- $wiring
    foreach ($oldPath in $wiring) {
        $currentPath = $oldPath -replace '^PsipND2Prototype/', 'PsipND3/'
        $expected = git rev-parse ":$oldPath"
        $actual = git hash-object -w -- $currentPath
        if ($LASTEXITCODE) { throw "Neperskaitytas $currentPath" }
        # Gynimo komentarai gali papildyti istorinį variantą. Vykdomos eilutės turi sutapti.
        git diff --quiet --exit-code -I "^ *//" $expected $actual
        if ($LASTEXITCODE) { throw "Pakeistas rikiavimo failas $currentPath" }
    }
    Set-Location PsipND3
    .\mvnw.cmd '-Dtest=SchedulingConfigurationTest,SchedulingServiceTest' test
    if ($LASTEXITCODE) { throw 'Rikiavimo testai nepraėjo.' }
} finally {
    $env:GIT_INDEX_FILE = $previous
    if (Test-Path -LiteralPath $tempIndex) { Remove-Item -LiteralPath $tempIndex }
    Pop-Location
}
