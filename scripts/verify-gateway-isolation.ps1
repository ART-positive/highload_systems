param()
$ErrorActionPreference = 'Stop'

$containerIds = @(docker compose ps -q)
if ($LASTEXITCODE -ne 0 -or $containerIds.Count -ne 7) {
    throw 'Start all seven Compose services before checking isolation'
}
$containerJson = docker inspect @containerIds
if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect Compose containers' }
$containers = ConvertFrom-Json -InputObject ($containerJson -join '')
$gateway = @($containers | Where-Object { $_.Config.Labels.'com.docker.compose.service' -eq 'api-gateway' })
if ($gateway.Count -ne 1) { throw 'Expected one api-gateway instance' }
$gateway = $gateway[0]
$networkNames = @($gateway.NetworkSettings.Networks.PSObject.Properties.Name)
$networkJson = docker network inspect @networkNames
if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect Gateway networks' }
$networks = ConvertFrom-Json -InputObject ($networkJson -join '')
$backend = @($networks | Where-Object { $_.Labels.'com.docker.compose.network' -eq 'backend' })
$public = @($networks | Where-Object { $_.Labels.'com.docker.compose.network' -eq 'public' })
if ($backend.Count -ne 1 -or $public.Count -ne 1) { throw 'Expected backend and public networks' }
$backend = $backend[0]
$public = $public[0]
if (-not $backend.Internal -or $backend.Options.'com.docker.network.bridge.gateway_mode_ipv4' -ne 'isolated') {
    throw 'Backend must be an internal isolated network'
}
if ($public.Internal) { throw 'Gateway public network must accept external connections' }

$privateEndpoints = @()
$httpPorts = @{
    'user-service' = 8081
    'course-service' = 8082
    'config-server' = 8888
    'discovery-server' = 8761
}
foreach ($container in $containers) {
    $service = $container.Config.Labels.'com.docker.compose.service'
    $bindings = @($container.HostConfig.PortBindings.PSObject.Properties | Where-Object { $null -ne $_.Value })
    if ($service -eq 'api-gateway') {
        if ($bindings.Count -ne 1 -or $bindings[0].Name -ne '8080/tcp') {
            throw 'Gateway must publish only its HTTP port'
        }
        continue
    }
    if ($bindings.Count -ne 0) { throw "Service $service publishes a port outside Gateway" }
    $attachedNetworks = @($container.NetworkSettings.Networks.PSObject.Properties.Name)
    if ($attachedNetworks.Count -ne 1 -or $attachedNetworks[0] -ne $backend.Name) {
        throw "Service $service must belong only to the private backend network"
    }
    if ($httpPorts.ContainsKey($service)) {
        $address = $container.NetworkSettings.Networks.PSObject.Properties[$backend.Name].Value.IPAddress
        $privateEndpoints += "http://${address}:$($httpPorts[$service])/actuator/health"
    }
}
Write-Output 'Isolation: only Gateway publishes a port; all other services use the isolated backend'

# Проверяем обход по IP из контейнера без подключения к backend.
$image = $gateway.Config.Image
docker run --rm --network $public.Name --entrypoint wget $image -q -T 5 -O /dev/null 'http://api-gateway:8080/actuator/health'
if ($LASTEXITCODE -ne 0) { throw 'External probe cannot reach Gateway; isolation check is inconclusive' }

foreach ($endpoint in $privateEndpoints) {
    $previousPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        docker run --rm --network $public.Name --entrypoint wget $image -q -T 3 -O /dev/null $endpoint 2>$null
        $probeExitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousPreference
    }
    if ($probeExitCode -eq 0) { throw "Gateway bypass is possible: $endpoint" }
    if ($probeExitCode -ne 1) { throw "Isolation probe failed unexpectedly with exit code $probeExitCode" }
}
Write-Output 'Isolation: Gateway is reachable, direct requests to all four backend applications are blocked'
exit 0
