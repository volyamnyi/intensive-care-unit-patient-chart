param([string]$Ddl = "$PSScriptRoot/../../db/mssql/llp")
$ErrorActionPreference = 'Stop'
$env:LEGACY_LAB_DDL = (Resolve-Path -LiteralPath $Ddl).Path
$env:LEGACY_LAB_HOST = 'imp' + [guid]::NewGuid().ToString('N').Substring(0,10)
$previousPassword = $env:MSSQL_SA_PASSWORD
$env:MSSQL_SA_PASSWORD = 'Test!9' + [guid]::NewGuid().ToString('N')
Push-Location $PSScriptRoot
try {
    $id = docker run --rm --pull never -d --hostname $env:LEGACY_LAB_HOST -p 127.0.0.1::1433 -e ACCEPT_EULA=Y -e MSSQL_PID=Developer -e MSSQL_SA_PASSWORD mcr.microsoft.com/mssql/server:2022-latest
    if ($LASTEXITCODE -or $id -notmatch '^[a-f0-9]{64}$') { throw 'Temporary SQL Server failed to start' }
    $binding = docker port $id 1433/tcp
    if ($binding -notmatch '^127\.0\.0\.1:(\d+)$') { throw 'Unexpected port binding' }
    $env:LEGACY_LAB_PORT = $Matches[1]
    for ($i=0; $i -lt 60; $i++) {
        docker exec $id sh -c 'SQLCMDPASSWORD="$MSSQL_SA_PASSWORD" /opt/mssql-tools18/bin/sqlcmd -C -S localhost -U sa -l 2 -b -Q "SELECT 1"' *> $null
        if (!$LASTEXITCODE) { break }
        Start-Sleep -Seconds 2
    }
    if ($i -eq 60) { throw 'SQL Server not ready' }
    Write-Output "Isolated SQL Server ready on $binding"
    mvn -o '-Dtest=ImportTest,SqlServerImportIT' test
    if ($LASTEXITCODE) { throw 'Integration tests failed' }
} finally {
    if ($id -match '^[a-f0-9]{64}$') { docker stop -t 5 $id | Out-Null }
    $env:MSSQL_SA_PASSWORD = $previousPassword
    $env:LEGACY_LAB_PORT = $env:LEGACY_LAB_HOST = $env:LEGACY_LAB_DDL = $null
    Pop-Location
}
