param([string[]]$Address = @())
$ErrorActionPreference = 'Stop'
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$marker = '# gmail-smtp-route'
$overridePath = Join-Path $root 'docker-compose.override.yml'
if ((Test-Path -LiteralPath $overridePath) -and -not ([IO.File]::ReadAllText($overridePath).StartsWith($marker))) {
    throw 'An existing local Compose override was preserved. Merge its settings manually.'
}
if (-not $Address.Count) {
    $statePath = Join-Path $root 'work/gmail-smtp-routes.json'
    if (Test-Path -LiteralPath $statePath) {
        $routes = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
        $Address += @($routes | ForEach-Object {$_.Prefix -replace '/32$', ''})
    }
    try {
        $Address += @((Resolve-DnsName smtp.gmail.com -Type A -ErrorAction Stop | Where-Object {$_.IPAddress}).IPAddress)
    } catch {
        Write-Warning 'DNS unavailable; trying previously recorded Gmail addresses.'
    }
}
$selected = $null
foreach ($candidate in @($Address | Where-Object {$_} | Sort-Object -Unique)) {
    $client = [Net.Sockets.TcpClient]::new()
    $tls = $null
    try {
        $parsed = [Net.IPAddress]::Parse($candidate)
        if ($parsed.AddressFamily -ne [Net.Sockets.AddressFamily]::InterNetwork) {continue}
        $connect = $client.ConnectAsync($candidate, 465)
        if (-not $connect.Wait(4000)) {throw 'SMTP connection timed out'}
        [void]$connect.GetAwaiter().GetResult()
        $client.ReceiveTimeout = 4000
        $client.SendTimeout = 4000
        $tls = [Net.Security.SslStream]::new($client.GetStream(), $false)
        $tls.ReadTimeout = 4000
        $tls.WriteTimeout = 4000
        $tls.AuthenticateAsClient('smtp.gmail.com', [Security.Cryptography.X509Certificates.X509CertificateCollection]::new(), [Security.Authentication.SslProtocols]::Tls12, $false)
        $reader = [IO.StreamReader]::new($tls)
        $greeting = $reader.ReadLine()
        if ($greeting -notmatch '^220 ') {throw 'Unexpected SMTP greeting'}
        $selected = $candidate
        break
    } catch {
        Write-Warning "Gmail endpoint $candidate unavailable: $($_.Exception.GetBaseException().Message)"
    } finally {
        if ($tls) {$tls.Dispose()}
        $client.Dispose()
    }
}
if (-not $selected) {throw 'No reachable Gmail endpoint with a valid TLS certificate was found'}
$yaml = "$marker`nservices:`n  notification-service:`n    extra_hosts:`n      - `"smtp.gmail.com:$selected`"`n"
[IO.File]::WriteAllText($overridePath, $yaml, [Text.UTF8Encoding]::new($false))
Write-Host "Verified Gmail TLS endpoint: $selected. Local Compose override saved."
Write-Host 'Apply: docker compose up -d --no-deps notification-service'
