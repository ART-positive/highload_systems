param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('config-server', 'discovery-server', 'api-gateway', 'user-service', 'course-service')]
    [string]$Service
)
$ErrorActionPreference = 'Stop'
$root = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$keys = switch ($Service) {
    'api-gateway' { @('USER_GATEWAY_TOKEN', 'COURSE_GATEWAY_TOKEN', 'COURSE_CLIENT_TOKEN') }
    'user-service' { @('USER_GATEWAY_TOKEN', 'USER_DB_PASSWORD') }
    'course-service' { @('COURSE_GATEWAY_TOKEN', 'COURSE_CLIENT_TOKEN', 'COURSE_DB_PASSWORD') }
    default { @() }
}
$keys = @($keys) + @('JWT_SECRET')
if ($Service -eq 'user-service') { $keys += @('BOOTSTRAP_PASSWORD', 'BOOTSTRAP_EMAIL') }
$envPath = Join-Path $root '.env'
if (Test-Path -LiteralPath $envPath) {
    foreach ($line in Get-Content -LiteralPath $envPath) {
        if ($line -match '^([A-Z_]+)=(.*)$' -and $keys -contains $Matches[1]) {
            if (-not [Environment]::GetEnvironmentVariable($Matches[1], 'Process')) {
                [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
            }
        }
    }
}
foreach ($key in $keys | Where-Object { $_ -like '*TOKEN' }) {
    if (-not [Environment]::GetEnvironmentVariable($key, 'Process')) {
        throw "Missing $key. Run scripts/init-gateway-secrets.ps1 first."
    }
}
$folder = if ($Service -in @('user-service', 'course-service')) { 'services' } else { 'infrastructure' }
$jar = Join-Path $root "$folder/$Service/target/$Service.jar"
if (-not (Test-Path -LiteralPath $jar)) { throw 'Build the project first: ./mvnw.cmd -B -ntp package -DskipTests' }
Push-Location $root
try {
    & java -jar $jar
    if ($LASTEXITCODE -ne 0) { throw "$Service exited with code $LASTEXITCODE" }
} finally { Pop-Location }
