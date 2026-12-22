param([switch]$Full, [switch]$Reactor, [switch]$Pdf, [switch]$Transfer, [switch]$Semantics, [switch]$Scale, [switch]$E2E, [switch]$Methods)
$ErrorActionPreference = 'Stop'
# Invoke via pwsh -File so the caller's environment remains untouched.
Get-ChildItem Env: | Where-Object { $_.Name -match '^(APP_|SPRING_|LLP_|VITE_)' } |
    ForEach-Object { Remove-Item -LiteralPath "Env:$($_.Name)" }
Get-Content -LiteralPath "$PSScriptRoot/.env" | ForEach-Object {
    if ($_ -match '^(APP_MIS_DB_(?:URL|USERNAME|PASSWORD)|LLP_FIXTURE_PASSWORD)=(.+)$') {
        Set-Item -LiteralPath "Env:$($Matches[1])" -Value $Matches[2]
    }
}
$env:APP_MIS_API_BASE_URL = 'http://127.0.0.1:9099'
$env:APP_JWT_SECRET = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(48))
$env:APP_DATASOURCE_POOL_MAX = '3'
foreach ($module in 'core','icu','prosth') {
    $prefix = "Env:APP_DATASOURCE_$($module.ToUpperInvariant())"
    Set-Item -LiteralPath "${prefix}_URL" -Value "jdbc:postgresql://127.0.0.1:15433/lab_$module"
    Set-Item -LiteralPath "${prefix}_USERNAME" -Value 'llp_fixture'
    Set-Item -LiteralPath "${prefix}_PASSWORD" -Value $env:LLP_FIXTURE_PASSWORD
}
$env:LLP_SOURCE_URL = 'jdbc:postgresql://127.0.0.1:15433/llp_fixture'
$env:LLP_SOURCE_USERNAME = 'llp_fixture'
$env:LLP_SOURCE_PASSWORD = $env:LLP_FIXTURE_PASSWORD
$env:LLP_CORE_URL = 'jdbc:postgresql://127.0.0.1:15433/lab_core'
$env:LLP_CORE_USERNAME = 'llp_fixture'
$env:LLP_CORE_PASSWORD = $env:LLP_FIXTURE_PASSWORD
if ($E2E) {
    Set-Location "$PSScriptRoot/../../backend"
    mvn -B -ntp -pl app -am package -DskipTests '-Dmaven.jar.forceCreation=true'
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
    Set-Location "$PSScriptRoot/../../tests"
    Remove-Item Env:DEBUG -ErrorAction SilentlyContinue
    $env:APP_LDAP_ENABLED = 'false'
    $env:APP_AUDIT_RELAY_POLL_MS = '250'
    $env:APP_SEED_DATA_ENABLED = 'true'
    $env:APP_PROSTHETICS_BRAK_NOTIFICATION_ENABLED = 'false'
    $env:APP_MIS_API_LOGIN = $env:APP_MIS_API_PASSWORD = $env:APP_MIS_API_INSTALLATION_GUID = 'e2e-stub'
    $env:APP_CORS_ALLOWED_ORIGINS = 'http://127.0.0.1:15173'
    $env:SPRING_PROFILES_ACTIVE = 'llp-mssql-lab'
    $env:VITE_API_BASE = '/api'
    $env:VITE_API_PROXY_TARGET = 'http://127.0.0.1:18085'
    $env:MIS_STUB_PORT = '9099'
    $roles = 'DOCTOR','DOCTOR','NURSE','NURSE','HEAD_OF_DEPARTMENT','ADMINISTRATOR'
    $suffix = [guid]::NewGuid().ToString('N').Substring(0,10)
    for ($i=1; $i -le $roles.Count; $i++) {
        Set-Item "Env:APP_TEST_USERNAME$i" "llp_test_${suffix}_$i"
        Set-Item "Env:APP_TEST_USERFULLNAME$i" "LLP Test $i"
        Set-Item "Env:APP_TEST_USERROLE$i" $roles[$i-1]
        Set-Item "Env:APP_TEST_PASSWORD$i" ([Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24)))
    }
    node ../docker/mssql/lab.cjs e2e
    exit $LASTEXITCODE
}
if ($Transfer) {
    Set-Location "$PSScriptRoot/../.."
    mvn -B -ntp -f tools/llp-transfer/pom.xml test '-Dllp.lab=true' '-Duser.timezone=Europe/Kyiv'
    exit $LASTEXITCODE
}
if ($Scale) {
    Set-Location "$PSScriptRoot/../.."
    mvn -B -ntp -f tools/llp-transfer/pom.xml test '-Dllp.lab=true' '-Dllp.scale=true' `
        '-Dtest=LlpTransferLabTest#aProfileSizedTransferAndVerify' '-Duser.timezone=Europe/Kyiv'
    exit $LASTEXITCODE
}
Set-Location "$PSScriptRoot/../../backend"
$goals = @('test', '-Dtest=LabTransferTest,MedicationSqlServerLabTest,LabAuditHashTest',
    '-Dsurefire.failIfNoSpecifiedTests=false')
if ($Full) { $goals = @('verify') }
if ($Methods) {
    $env:SPRING_PROFILES_ACTIVE = 'llp-mssql-lab'
    $goals = @('test', '-Dtest=PrescriptionControllerTest,PrescriptionItemServiceTest,PrescriptionItemPackageIntegrationTest,MedicineCategoryResolverTest,AntibioticReportTest',
        '-Dsurefire.failIfNoSpecifiedTests=false')
}
$modules = @('-pl', 'medication-sheet', '-am')
if ($Reactor) { $modules = @(); $goals = @('verify') }
if ($Pdf) {
    $env:SPRING_PROFILES_ACTIVE = 'llp-mssql-lab'
    $goals = @('test', '-Dllp.workflow=true', '-Dtest=PrescriptionPdfIntegrationSmokeTest,MedicationWorkflowLabTest',
        '-Dsurefire.failIfNoSpecifiedTests=false')
}
if ($Semantics) {
    $goals = @('test', '-Dtest=MedicationConcurrencyLabTest,MedicationItemLabTest', '-Dllp.semantics=true',
        '-Dsurefire.failIfNoSpecifiedTests=false')
}
mvn -B -ntp @modules '-Duser.timezone=Europe/Kyiv' '-Dllp.lab=true' '-Dllp.transfer=true' @goals
exit $LASTEXITCODE
