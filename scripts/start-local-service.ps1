param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('config-server', 'discovery-server', 'api-gateway', 'user-service', 'course-service', 'file-service', 'notification-service')]
    [string]$Service
)
$ErrorActionPreference = 'Stop'
$root = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$keys = switch ($Service) {
    'api-gateway' { @('USER_GATEWAY_TOKEN', 'COURSE_GATEWAY_TOKEN', 'COURSE_CLIENT_TOKEN', 'FILE_GATEWAY_TOKEN', 'NOTIFICATION_GATEWAY_TOKEN') }
    'user-service' { @('USER_GATEWAY_TOKEN', 'USER_DB_PASSWORD') }
    'course-service' { @('COURSE_GATEWAY_TOKEN', 'COURSE_CLIENT_TOKEN', 'COURSE_DB_PASSWORD') }
    'file-service' { @('FILE_GATEWAY_TOKEN', 'FILE_DB_PASSWORD', 'S3_ENDPOINT', 'S3_REGION', 'S3_BUCKET', 'S3_ACCESS_KEY', 'S3_SECRET_KEY', 'S3_CREATE_BUCKET') }
    'notification-service' { @('NOTIFICATION_GATEWAY_TOKEN', 'NOTIFICATION_DB_PASSWORD') }
    default { @() }
}
$keys = @($keys) + @('JWT_SECRET', 'KAFKA_BOOTSTRAP_SERVERS', 'MESSAGING_ENABLED', 'SMTP_HOST', 'SMTP_PORT', 'SMTP_USERNAME', 'SMTP_PASSWORD', 'SMTP_AUTH', 'SMTP_TLS', 'MAIL_FROM', 'MAIL_REDIRECT_TO', 'MAILPIT_COPY_ENABLED', 'MAILPIT_SMTP_HOST', 'MAILPIT_SMTP_PORT')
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
$folder = if ($Service -in @('user-service', 'course-service', 'file-service', 'notification-service')) { 'services' } else { 'infrastructure' }
$jar = Join-Path $root "$folder/$Service/target/$Service.jar"
if (-not (Test-Path -LiteralPath $jar)) { throw 'Build the project first: ./mvnw.cmd -B -ntp package -DskipTests' }
Push-Location $root
try {
    & java -jar $jar
    if ($LASTEXITCODE -ne 0) { throw "$Service exited with code $LASTEXITCODE" }
} finally { Pop-Location }
