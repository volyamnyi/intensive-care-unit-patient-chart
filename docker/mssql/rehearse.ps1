# Run against the disposable llp-lab fixtures only. Never overlap test processes.
$ErrorActionPreference = 'Stop'
$runner = Join-Path $PSScriptRoot 'test.ps1'
node "$PSScriptRoot/lab.cjs" verify
if ($LASTEXITCODE) { throw 'LLPLab schema verification failed' }

foreach ($suite in 'Runtime', 'Pdf', 'Transfer', 'Scale', 'Semantics') {
    $options = @('-NoProfile', '-File', $runner)
    if ($suite -ne 'Runtime') { $options += "-$suite" }
    Write-Host "[$suite]"
    $passed = 0
    $verified = $false
    pwsh @options 2>&1 | ForEach-Object {
        $line = "$_" -replace '\x1b\[[0-9;]*m', ''
        if ($line -match 'Tests run: (\d+), Failures: 0, Errors: 0, Skipped: (\d+)\s*$') {
            $passed += [int]$Matches[1] - [int]$Matches[2]
        }
        if ($suite -eq 'Scale' -and $line -match '^(table=\w+ source=|source_rows=|RESULT=|scale transfer_ms=)') {
            Write-Host $line
            if ($line -eq 'RESULT=PASS discrepancies=0') { $verified = $true }
        }
    }
    if ($LASTEXITCODE -or !$passed -or ($suite -eq 'Scale' -and !$verified)) {
        throw "LLPLab $suite failed or did not run. See Maven surefire-reports."
    }
    Write-Host "PASS: $passed"
}
Write-Host 'LLPLab rehearsal passed'
