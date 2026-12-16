param(
    [string]$Jar = "$PSScriptRoot/../../backend/app/target/app-1.0.0.jar",
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$SpringArgs
)
$ErrorActionPreference = 'Stop'
$envFile = Join-Path $PSScriptRoot '.env'
if (-not (Test-Path -LiteralPath $envFile)) {
    throw 'Missing docker/mssql/.env. Run node docker/mssql/lab.cjs setup.'
}
$loaded = @{}
Get-Content -LiteralPath $envFile -Encoding utf8 | ForEach-Object {
    if ($_ -match '^APP_MIS_DB_(URL|USERNAME|PASSWORD)=(.+)$') {
        $loaded["APP_MIS_DB_$($Matches[1])"] = $Matches[2]
    }
}
foreach ($key in 'APP_MIS_DB_URL', 'APP_MIS_DB_USERNAME', 'APP_MIS_DB_PASSWORD') {
    if (-not $loaded.ContainsKey($key)) {
        throw "Incomplete APP_MIS_DB_* configuration in docker/mssql/.env ($key)"
    }
    Set-Item -LiteralPath "Env:$key" -Value $loaded[$key]
}
if (-not [string]::IsNullOrWhiteSpace($env:SPRING_PROFILES_ACTIVE)) {
    $profiles = @($env:SPRING_PROFILES_ACTIVE.Split(',') |
        ForEach-Object { $_.Trim() } | Where-Object { $_ })
    if ($profiles -contains 'llp-mssql-lab') {
        throw 'llp-mssql-lab is a separate lab profile. Use the default profile for local launch.'
    }
}
if (-not (Test-Path -LiteralPath $Jar)) {
    throw 'Build the monolith first: mvn -B -ntp -pl app -am package -DskipTests'
}
Write-Host 'Starting app: APP_MIS_DB_* loaded from docker/mssql/.env for the Docker SQL Server (values not echoed).'
& java '-Duser.timezone=Europe/Kyiv' '-jar' $Jar @SpringArgs
exit $LASTEXITCODE
