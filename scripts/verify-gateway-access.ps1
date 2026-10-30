param(
    [string]$GatewayUrl = 'http://localhost:8080',
    [string]$UserUrl = 'http://localhost:8081',
    [string]$CourseUrl = 'http://localhost:8082'
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$http = [System.Net.Http.HttpClient]::new()
$http.Timeout = [TimeSpan]::FromSeconds(15)
function Check-Response {
    param([string]$Method, [string]$Url, [int]$Expected, [switch]$Forged)
    $request = [System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::new($Method), $Url)
    if ($Forged) {
        $request.Headers.Add('X-Gateway-Token', 'forged')
        $request.Headers.Add('X-Service-Token', 'forged')
        $request.Headers.Add('X-Forwarded-For', '127.0.0.1')
    }
    try {
        $response = $http.SendAsync($request).GetAwaiter().GetResult()
        try {
            if ([int]$response.StatusCode -ne $Expected) {
                throw "$Method $Url : expected $Expected, received $([int]$response.StatusCode)"
            }
            Write-Output "$Expected $Method $Url (forged headers: $Forged)"
        } finally { $response.Dispose() }
    } finally { $request.Dispose() }
}
try {
    Check-Response GET "$GatewayUrl/api/v1/users?size=1" 200
    Check-Response GET "$GatewayUrl/api/v1/courses?size=1" 200
    Check-Response GET "$GatewayUrl/api/v1/users?size=1" 200 -Forged
    foreach ($url in @("$UserUrl/api/v1/users", "$CourseUrl/api/v1/courses",
            "$UserUrl/v3/api-docs", "$CourseUrl/actuator/health")) {
        Check-Response GET $url 403
        Check-Response GET $url 403 -Forged
    }
    Check-Response PUT "$UserUrl/internal/users/1/reference?role=STUDENT" 403
    Check-Response PUT "$GatewayUrl/internal/users/1/reference?role=STUDENT" 403
    Check-Response PUT "$GatewayUrl/internal/users/1/reference?role=STUDENT" 403 -Forged
    Write-Output 'Gateway access verification passed without Docker commands.'
} finally { $http.Dispose() }
