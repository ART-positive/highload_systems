$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$settings = @{}
Get-Content (Join-Path $PSScriptRoot '../.env') | ForEach-Object {
    if ($_ -match '^([A-Z_]+)=(.*)$') { $settings[$Matches[1]] = $Matches[2] }
}
$http = [System.Net.Http.HttpClient]::new()
$http.Timeout = [TimeSpan]::FromSeconds(15)
function Api {
    param([string]$Method, [string]$Path, $Body, [string]$Token, [int]$Expected = 200)
    $request = [System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::new($Method), "$BaseUrl$Path")
    if ($Token) { $request.Headers.Authorization = [System.Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $Token) }
    if ($null -ne $Body) { $request.Content = [System.Net.Http.StringContent]::new(($Body | ConvertTo-Json -Depth 5), [Text.Encoding]::UTF8, 'application/json') }
    try {
        $response = $http.SendAsync($request).GetAwaiter().GetResult()
        try {
            $text = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            if ([int]$response.StatusCode -ne $Expected) {
                $errorResponse = [System.InvalidOperationException]::new("$Method $Path expected $Expected, got $([int]$response.StatusCode): $text")
                $errorResponse.Data['StatusCode'] = [int]$response.StatusCode
                throw $errorResponse
            }
            Write-Host "$Expected $Method $Path"
            if ($text) { return ($text | ConvertFrom-Json) }
        } finally { $response.Dispose() }
    } finally { $request.Dispose() }
}
function Login([string]$Email, [string]$Password) {
    return (Api POST '/api/v1/auth/login' @{email=$Email;password=$Password}).accessToken
}

function Wait-Login {
    param([string]$Email,[string]$Password)
    $deadline=[DateTime]::UtcNow.AddSeconds(150)
    do {
        try { return (Login $Email $Password) }
        catch {
            $status=$_.Exception.Data['StatusCode']
            if(($status -and $status -ne 503 -and $status -ne 500) -or [DateTime]::UtcNow -ge $deadline){throw}
            Write-Host 'WAIT: Gateway/User Service startup';Start-Sleep -Seconds 3
        }
    } while($true)
}
