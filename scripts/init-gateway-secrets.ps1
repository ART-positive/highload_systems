$ErrorActionPreference = 'Stop'
$envPath = Join-Path $PSScriptRoot '../.env'
$lines = if (Test-Path -LiteralPath $envPath) { @(Get-Content -LiteralPath $envPath) } else { @() }
$generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try {
    foreach ($name in @('USER_GATEWAY_TOKEN', 'COURSE_GATEWAY_TOKEN', 'COURSE_CLIENT_TOKEN', 'JWT_SECRET', 'BOOTSTRAP_PASSWORD', 'FILE_GATEWAY_TOKEN', 'NOTIFICATION_GATEWAY_TOKEN', 'S3_SECRET_KEY')) {
        $existing = @($lines | Where-Object { $_ -match "^${name}=.+$" })
        if ($existing.Count -gt 0) { continue }
        $bytes = New-Object byte[] 32
        $generator.GetBytes($bytes)
        $value = [Convert]::ToBase64String($bytes)
        $lines = @($lines | Where-Object { $_ -notmatch "^${name}=" }) + "${name}=$value"
    }
    [System.IO.File]::WriteAllLines([System.IO.Path]::GetFullPath($envPath), [string[]]$lines, [System.Text.UTF8Encoding]::new($false))
} finally { $generator.Dispose() }
Write-Output 'Gateway secrets are ready in .env (ignored by Git). Existing values were preserved.'
Write-Output 'Supervisor password: BOOTSTRAP_PASSWORD in .env. Open locally: notepad .env'
Write-Output 'Supervisor email: BOOTSTRAP_EMAIL in .env, or supervisor@example.org when not configured.'
