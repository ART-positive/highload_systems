param([string]$BaseUrl = 'http://localhost:8080')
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
try {
    $email = if ($settings['BOOTSTRAP_EMAIL']) { $settings['BOOTSTRAP_EMAIL'] } else { 'supervisor@example.org' }
    $deadline = [DateTime]::UtcNow.AddSeconds(150)
    do {
        try { $supervisor = Login $email $settings['BOOTSTRAP_PASSWORD']; break }
        catch {
            $status = $_.Exception.Data['StatusCode']
            if (($status -and $status -ne 503) -or [DateTime]::UtcNow -ge $deadline) { throw }
            Write-Host "WAIT: login endpoint is not ready. Retry in 3 seconds. $($_.Exception.Message)"
            Start-Sleep -Seconds 3
        }
    } while ($true)
    $null = Api GET '/api/v1/courses' $null '' 401
    $null = Api GET '/api/v1/courses' $null 'broken.jwt' 401
    $null = Api POST '/api/v1/auth/login' @{email=$email;password='wrong'} '' 401
    $suffix = [guid]::NewGuid().ToString('N').Substring(0,8)
    $password = 'TestPassword123!'
    $accounts = @{}
    foreach ($role in @('PROFESSOR', 'STUDENT', 'ADMIN')) {
        $user = Api POST '/api/v1/users' @{fullName="Test $role";email="$role-$suffix@example.org";role=$role;active=$true;password=$password} $supervisor 201
        if ($user.PSObject.Properties.Name -match 'password') { throw 'Password leaked in response' }
        $accounts[$role] = @{user=$user;token=(Login $user.email $password)}
    }
    $student = $accounts['STUDENT']; $professor = $accounts['PROFESSOR']; $admin = $accounts['ADMIN']
    $creation = @{fullName='Forbidden';email="forbidden-$suffix@example.org";role='SUPERVISOR';active=$true;password=$password}
    $null = Api POST '/api/v1/users' $creation $student.token 403
    $null = Api POST '/api/v1/users' $creation $admin.token 403
    $null = Api PUT "/api/v1/users/$($student.user.id)" @{fullName='Student';email=$student.user.email;role='SUPERVISOR';active=$true} $student.token 403
    $courseBody = @{title='Security test';description='';professorId=$professor.user.id;capacity=10;startDate=[DateTime]::UtcNow.AddDays(7).ToString('yyyy-MM-dd');endDate=[DateTime]::UtcNow.AddDays(30).ToString('yyyy-MM-dd')}
    $null = Api POST '/api/v1/courses' $courseBody $student.token 403
    $deadline = [DateTime]::UtcNow.AddSeconds(150)
    do {
        try { $course = Api POST '/api/v1/courses' $courseBody $professor.token 201; break }
        catch {
            $status = $_.Exception.Data['StatusCode']
            if ($status -ne 503 -or [DateTime]::UtcNow -ge $deadline) { throw }
            $remaining = [int]($deadline - [DateTime]::UtcNow).TotalSeconds
            Write-Host "WAIT: professor -> course-service -> Gateway -> user-service returned 503. Circuit Breaker may be OPEN. Retry in 3s; timeout in ${remaining}s."
            Start-Sleep -Seconds 3
        }
    } while ($true)
    $null = Api PATCH "/api/v1/courses/$($course.id)/status" @{status='ENROLLMENT_OPEN'} $professor.token
    $null = Api POST '/api/v1/enrollments' @{studentId=$student.user.id;courseId=$course.id} $student.token 201
    $null = Api POST '/api/v1/enrollments' @{studentId=$professor.user.id;courseId=$course.id} $student.token 403
    $own = @(Api GET '/api/v1/enrollments' $null $student.token)
    if (@($own | Where-Object { $_.studentId -ne $student.user.id }).Count) { throw 'Foreign enrollments leaked' }
    $null = Api GET "/api/v1/enrollments?studentId=$($professor.user.id)" $null $student.token 403
    $null = Api PUT "/api/v1/users/$($student.user.id)/password" @{password='ReplacementPassword123!'} $student.token 403
    $null = Api PUT "/api/v1/users/$($student.user.id)/password" @{password='ReplacementPassword123!'} $supervisor 204
    $null = Api POST '/api/v1/auth/login' @{email=$student.user.email;password=$password} '' 401
    $null = Login $student.user.email 'ReplacementPassword123!'
    $null = Api DELETE "/api/v1/enrollments/$($own[0].id)" $null $student.token 204
    $null = Api PATCH "/api/v1/courses/$($course.id)/status" @{status='CANCELLED'} $professor.token
    Write-Host 'Laboratory 3 verification passed: JWT, roles, ownership, token relay and password reset.'
} finally { $http.Dispose() }
