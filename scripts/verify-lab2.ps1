param(
    [string]$BaseUrl = 'http://localhost:8080',
    [switch]$ExerciseFailure
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$http = [System.Net.Http.HttpClient]::new()
$http.Timeout = [TimeSpan]::FromSeconds(15)

function Request-Api {
    param([string]$Method, [string]$Path, [object]$Body, [int]$Expected = 200)
    $request = [System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::new($Method), "$BaseUrl$Path")
    if ($null -ne $Body) {
        $request.Content = [System.Net.Http.StringContent]::new(($Body | ConvertTo-Json -Depth 8), [Text.Encoding]::UTF8, 'application/json')
    }
    try {
        $response = $http.SendAsync($request).GetAwaiter().GetResult()
        try {
            $bodyText = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            if ([int]$response.StatusCode -ne $Expected) {
                throw "$Method $Path : expected $Expected, got $([int]$response.StatusCode): $bodyText"
            }
            if ($bodyText) { return ($bodyText | ConvertFrom-Json) }
        } finally { $response.Dispose() }
    } finally { $request.Dispose() }
}

function Wait-Catalog {
    $deadline = [DateTime]::UtcNow.AddSeconds(90)
    do {
        try { $null = Request-Api GET '/api/v1/courses?size=1'; return }
        catch { if ([DateTime]::UtcNow -ge $deadline) { throw }; Start-Sleep -Seconds 2 }
    } while ($true)
}

function Read-InternalJson {
    param([string]$Url)
    $json = docker compose exec -T api-gateway wget -q -T 10 -O - --header 'Accept: application/json' $Url
    if ($LASTEXITCODE -ne 0) { throw "Cannot read internal endpoint: $Url" }
    return (($json -join '') | ConvertFrom-Json)
}

try {
    Wait-Catalog
    & "$PSScriptRoot/verify-gateway-isolation.ps1"
    if (-not $?) { throw 'Gateway isolation verification failed' }
    $config = Read-InternalJson 'http://config-server:8888/course-service/default'
    if (-not ($config.propertySources | Where-Object { $_.source.'app.configuration-source' -eq 'config-server' })) {
        throw 'Config Server did not return the shared configuration'
    }
    Write-Output 'Config Server: shared and service configuration available'
    $openWait = @($config.propertySources | ForEach-Object {
        $_.source.'resilience4j.circuitbreaker.instances.userDirectory.wait-duration-in-open-state'
    } | Where-Object { $null -ne $_ })
    if ($openWait.Count -eq 0 -or $openWait[0] -ne '60s') { throw 'Expected a 60s Circuit Breaker recovery delay' }
    $deadline = [DateTime]::UtcNow.AddSeconds(90)
    do {
        $registry = Read-InternalJson 'http://discovery-server:8761/eureka/apps'
        $registered = @($registry.applications.application | ForEach-Object { $_.name })
        $missing = @(@('USER-SERVICE','COURSE-SERVICE','API-GATEWAY','CONFIG-SERVER') | Where-Object { $_ -notin $registered })
        if ($missing.Count -eq 0) { break }
        if ([DateTime]::UtcNow -ge $deadline) { throw "Missing Eureka services: $missing" }
        Start-Sleep -Seconds 2
    } while ($true)
    Write-Output "Eureka: $($registered -join ', ')"

    $userSpec = Request-Api GET '/docs/users'
    $courseSpec = Request-Api GET '/docs/courses'
    $swagger = Invoke-WebRequest "$BaseUrl/swagger-ui/index.html" -UseBasicParsing
    if ($swagger.StatusCode -ne 200) { throw 'Swagger UI is unavailable' }
    $swaggerConfig = Request-Api GET '/v3/api-docs/swagger-config'
    if (@($swaggerConfig.urls).Count -ne 2) { throw 'Swagger UI must expose both services' }
    if (-not $userSpec.paths.'/api/v1/users' -or -not $courseSpec.paths.'/api/v1/courses') { throw 'API documentation routes are missing' }
    foreach ($spec in @($userSpec, $courseSpec)) {
        foreach ($server in $spec.servers) {
            if ($server.url -ne '/' -and $server.url.TrimEnd('/') -ne $BaseUrl.TrimEnd('/')) {
                throw "Swagger targets a backend instead of Gateway: $($server.url)"
            }
        }
    }
    $null = Request-Api PUT '/internal/users/1/reference?role=STUDENT' $null 403
    foreach ($path in @('/eureka/apps', '/course-service/default', '/actuator/circuitbreakers')) {
        $null = Request-Api GET $path $null 404
    }
    Write-Output 'Gateway: both OpenAPI documents available, internal API requires service credentials'
    & "$PSScriptRoot/demo.ps1" -BaseUrl $BaseUrl
    if (-not $?) { throw 'Demo failed' }

    if ($ExerciseFailure) {
        $suffix = [Guid]::NewGuid().ToString('N').Substring(0,8)
        $professor = Request-Api POST '/api/v1/users' @{
            fullName='Resilience Professor'; email="resilience-$suffix@example.org"; role='PROFESSOR'; active=$true
        } 201
        $courseBody = @{
            title='Resilience Test'; description=''; professorId=$professor.id; capacity=1
            startDate=[DateTime]::UtcNow.AddDays(7).ToString('yyyy-MM-dd')
            endDate=[DateTime]::UtcNow.AddDays(30).ToString('yyyy-MM-dd')
        }
        try {
            docker compose stop user-service
            if ($LASTEXITCODE -ne 0) { throw 'Cannot stop user-service' }
            for ($i=0; $i -lt 6; $i++) { $null = Request-Api POST '/api/v1/courses' $courseBody 503 }
            $null = Request-Api GET '/api/v1/courses?size=1'
            $circuitText = docker compose exec -T course-service sh -c 'wget -q -O - --header=X-Gateway-Token:$COURSE_GATEWAY_TOKEN http://127.0.0.1:8082/actuator/circuitbreakers'
            if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect Circuit Breaker' }
            $circuit = ($circuitText -join '') | ConvertFrom-Json
            if ($circuit.circuitBreakers.userDirectory.state -ne 'OPEN') { throw "Expected OPEN: $circuitText" }
            Write-Output 'Dependency stopped: mutations return 503, catalog remains available, circuit is OPEN'
        } finally {
            docker compose start user-service
            if ($LASTEXITCODE -ne 0) { throw 'Cannot restore user-service; run docker compose start user-service' }
        }
        $deadline = [DateTime]::UtcNow.AddSeconds(120)
        do {
            try { $null = Request-Api GET "/api/v1/users/$($professor.id)"; break }
            catch { if ([DateTime]::UtcNow -ge $deadline) { throw }; Start-Sleep -Seconds 2 }
        } while ($true)
        $deadline = [DateTime]::UtcNow.AddSeconds(180)
        do {
            try { $first = Request-Api POST '/api/v1/courses' $courseBody 201; break }
            catch { if ([DateTime]::UtcNow -ge $deadline) { throw }; Start-Sleep -Seconds 3 }
        } while ($true)
        $second = Request-Api POST '/api/v1/courses' $courseBody 201
        $circuitText = docker compose exec -T course-service sh -c 'wget -q -O - --header=X-Gateway-Token:$COURSE_GATEWAY_TOKEN http://127.0.0.1:8082/actuator/circuitbreakers'
        if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect Circuit Breaker after recovery' }
        $circuit = ($circuitText -join '') | ConvertFrom-Json
        if ($circuit.circuitBreakers.userDirectory.state -ne 'CLOSED') { throw "Expected CLOSED: $circuitText" }
        $null = Request-Api DELETE "/api/v1/courses/$($first.id)" $null 204
        $null = Request-Api DELETE "/api/v1/courses/$($second.id)" $null 204
        Write-Output 'Dependency restored: successful Feign requests, circuit is CLOSED'
    }
    Write-Output 'Laboratory 2 verification passed'
} finally { $http.Dispose() }
