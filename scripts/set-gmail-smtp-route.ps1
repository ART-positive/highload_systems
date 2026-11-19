#Requires -RunAsAdministrator
param(
    [switch]$Remove,
    [switch]$RefreshDns,
    [string[]]$AdditionalAddress = @()
)
$ErrorActionPreference = 'Stop'
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$stateDirectory = Join-Path $root 'work'
[void](New-Item -ItemType Directory -Path $stateDirectory -Force)
$statePath = Join-Path $stateDirectory 'gmail-smtp-routes.json'
function Expand-OwnedRoutes($entries) {
    foreach ($entry in $entries) {
        if ($entry.PSObject.Properties['value']) {
            Expand-OwnedRoutes $entry.value
        } else {
            if (-not $entry.Prefix -or -not $entry.InterfaceIndex -or -not $entry.NextHop) {
                throw 'Invalid route state: no routes were changed'
            }
            [pscustomobject]@{Prefix=$entry.Prefix; InterfaceIndex=[int]$entry.InterfaceIndex; NextHop=$entry.NextHop}
        }
    }
}
$owned = @()
if (Test-Path -LiteralPath $statePath) {
    $parsed = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
    $owned = @(Expand-OwnedRoutes $parsed)
}
if ($Remove) {
    foreach ($entry in $owned) {
        Get-NetRoute -DestinationPrefix $entry.Prefix -InterfaceIndex $entry.InterfaceIndex -PolicyStore ActiveStore -ErrorAction SilentlyContinue |
            Where-Object {$_.NextHop -eq $entry.NextHop -and $_.RouteMetric -eq 1} |
            Remove-NetRoute -Confirm:$false
    }
    '[]' | Set-Content -LiteralPath $statePath -Encoding UTF8
    $overridePath = Join-Path $root 'docker-compose.override.yml'
    if ((Test-Path -LiteralPath $overridePath) -and [IO.File]::ReadAllText($overridePath).StartsWith('# gmail-smtp-route')) {
        [IO.File]::WriteAllText($overridePath, "# gmail-smtp-route`nservices: {}`n", [Text.UTF8Encoding]::new($false))
    }
    Write-Host 'Removed only routes recorded by this script. VPN was not changed.'
    Write-Host 'Apply: docker compose up -d --no-deps notification-service'
    return
}
$physical = @(Get-NetAdapter -Physical | Where-Object {$_.Status -eq 'Up'} | ForEach-Object {$_.ifIndex})
$gateway = Get-NetRoute -AddressFamily IPv4 -DestinationPrefix '0.0.0.0/0' |
    Where-Object {$physical -contains $_.InterfaceIndex -and $_.NextHop -ne '0.0.0.0'} |
    Sort-Object RouteMetric | Select-Object -First 1
if (-not $gateway) {throw 'No physical network default gateway was found'}
$addresses = @($owned | ForEach-Object {$_.Prefix -replace '/32$', ''})
$addresses += $AdditionalAddress
if ($RefreshDns -or -not $addresses.Count) {
    try {
        $addresses += @((Resolve-DnsName smtp.gmail.com -Type A -ErrorAction Stop | Where-Object {$_.IPAddress}).IPAddress)
    } catch {
        Write-Warning 'DNS unavailable; using previously recorded Gmail routes.'
    }
}
if (-not $addresses.Count) {throw 'No Gmail IPv4 addresses available'}
foreach ($address in @($addresses | Sort-Object -Unique)) {
    $parsed = [Net.IPAddress]::Parse($address)
    if ($parsed.AddressFamily -ne [Net.Sockets.AddressFamily]::InterNetwork) {throw 'Expected an IPv4 address'}
    $prefix = "$address/32"
    $existing = @(Get-NetRoute -DestinationPrefix $prefix -PolicyStore ActiveStore -ErrorAction SilentlyContinue)
    if ($existing.Count) {
        if ($existing | Where-Object {$_.InterfaceIndex -eq $gateway.InterfaceIndex -and $_.NextHop -eq $gateway.NextHop}) {
            continue
        }
        $foreign = @($existing | Where-Object {
            $route = $_
            -not ($owned | Where-Object {$_.Prefix -eq $prefix -and $_.InterfaceIndex -eq $route.InterfaceIndex -and $_.NextHop -eq $route.NextHop -and $route.RouteMetric -eq 1})
        })
        if ($foreign.Count) {
            throw "Another explicit route already exists for $prefix; it was not changed"
        }
        $existing | Remove-NetRoute -Confirm:$false
    }
    New-NetRoute -DestinationPrefix $prefix -InterfaceIndex $gateway.InterfaceIndex -NextHop $gateway.NextHop -RouteMetric 1 -PolicyStore ActiveStore | Out-Null
    $owned = @($owned | Where-Object {$_.Prefix -ne $prefix})
    $owned += [pscustomobject]@{Prefix=$prefix; InterfaceIndex=$gateway.InterfaceIndex; NextHop=$gateway.NextHop}
    ConvertTo-Json -InputObject @($owned) | Set-Content -LiteralPath $statePath -Encoding UTF8
    Write-Host "Gmail SMTP route: $prefix via $($gateway.InterfaceAlias)"
}
Write-Host 'Temporary Gmail routes are ready. They expire after Windows restart. VPN stays enabled.'
& (Join-Path $PSScriptRoot 'set-gmail-smtp-host.ps1') -Address @($addresses)
