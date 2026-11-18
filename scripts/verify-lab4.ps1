param(
    [string]$BaseUrl = 'http://localhost:8080',
    [switch]$ExerciseFailure
)
. "$PSScriptRoot/verification-api.ps1"
function Wait-Notification {
    param([string]$Token,[string]$Type,[string]$Contains)
    $deadline=[DateTime]::UtcNow.AddSeconds(120)
    do {
        try { $items=@(Api GET '/api/v1/notifications?size=50' $null $Token) }
        catch {
            $status=$_.Exception.Data['StatusCode']
            if(($status -and $status -ne 503 -and $status -ne 500) -or [DateTime]::UtcNow -ge $deadline){throw}
            Write-Host 'WAIT: notification-service is restarting';Start-Sleep -Seconds 3;continue
        }
        $found=@($items | Where-Object { $_.type -eq $Type -and $_.message.Contains($Contains) })
        if($found.Count -gt 0){return $found[0]}
        if([DateTime]::UtcNow -ge $deadline){throw "Notification $Type was not delivered"}
        Write-Host "WAIT: Kafka -> notification-service: $Type"
        Start-Sleep -Seconds 3
    } while($true)
}
function Upload-Probe {
    param([string]$Token,[string]$Name)
    $request=[System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::Post,"$BaseUrl/api/v1/files")
    $request.Headers.Authorization=[System.Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer',$Token)
    $multipart=[System.Net.Http.MultipartFormDataContent]::new()
    $multipart.Add([System.Net.Http.ByteArrayContent]::new([Text.Encoding]::UTF8.GetBytes('Kafka file probe')),'file',$Name)
    $request.Content=$multipart
    try {
        $response=$http.SendAsync($request).GetAwaiter().GetResult()
        try {
            $body=$response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            if([int]$response.StatusCode -ne 201){throw "Upload expected 201, got $([int]$response.StatusCode): $body"}
            Write-Host '201 POST /api/v1/files'
            return ($body | ConvertFrom-Json)
        } finally {$response.Dispose()}
    } finally {$request.Dispose()}
}
function Assert-Topics {
    $text=docker compose exec -T kafka-1 /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka-1:9092 --describe
    if($LASTEXITCODE -ne 0){throw 'Cannot inspect Kafka topics'}
    foreach($name in @('user-events','course-events','file-events','events.DLT')){
        if(-not ($text | Where-Object { $_ -match "Topic: $([regex]::Escape($name))\s" -and $_ -match 'ReplicationFactor: 3' -and $_ -match 'PartitionCount: 3' })){
            throw "Expected three partitions and three replicas for $name"
        }
    }
    Write-Host 'Kafka: four topics, three partitions and three replicas each'
}
try {
    $email=if($settings['BOOTSTRAP_EMAIL']){$settings['BOOTSTRAP_EMAIL']}else{'supervisor@example.org'}
    $supervisor=Wait-Login $email $settings['BOOTSTRAP_PASSWORD']
    $suffix=[guid]::NewGuid().ToString('N').Substring(0,8)
    $password='Lab4Password123!'
    $student=Api POST '/api/v1/users' @{fullName='Lab4 Student';email="lab4-$suffix@example.org";role='STUDENT';active=$true;password=$password} $supervisor 201
    $studentToken=Login $student.email $password
    Write-Host "Demo student: $($student.email), id=$($student.id)"
    $professor=Api POST '/api/v1/users' @{fullName='Lab4 Professor';email="lab4-prof-$suffix@example.org";role='PROFESSOR';active=$true;password=$password} $supervisor 201
    $professorToken=Login $professor.email $password
    $title="Lab4-$suffix"
    $body=@{title=$title;description='';professorId=$professor.id;capacity=10;startDate=[DateTime]::UtcNow.AddDays(7).ToString('yyyy-MM-dd');endDate=[DateTime]::UtcNow.AddDays(30).ToString('yyyy-MM-dd')}
    $deadline=[DateTime]::UtcNow.AddSeconds(150)
    do {
        try {$course=Api POST '/api/v1/courses' $body $professorToken 201;break}
        catch {
            if($_.Exception.Data['StatusCode'] -ne 503 -or [DateTime]::UtcNow -ge $deadline){throw}
            Write-Host 'WAIT: Feign discovery/Circuit Breaker readiness';Start-Sleep -Seconds 3
        }
    } while($true)
    $null=Api PATCH "/api/v1/courses/$($course.id)/status" @{status='ENROLLMENT_OPEN'} $professorToken
    $enrollment=Api POST '/api/v1/enrollments' @{studentId=$student.id;courseId=$course.id} $studentToken 201
    $notice=Wait-Notification $studentToken ENROLLED $title
    $null=Api PATCH "/api/v1/notifications/$($notice.id)/read" $null $studentToken 204
    $null=Api PATCH "/api/v1/notifications/$($notice.id)/read" $null $professorToken 404
    $file=Upload-Probe $studentToken "lab4-$suffix.txt"
    $request=[System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::Get,"$BaseUrl/api/v1/files/$($file.id)")
    $request.Headers.Authorization=[System.Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer',$studentToken)
    try {
        $response=$http.SendAsync($request).GetAwaiter().GetResult()
        try {
            if([int]$response.StatusCode -ne 200 -or $response.Content.ReadAsStringAsync().GetAwaiter().GetResult() -ne 'Kafka file probe'){throw 'Downloaded bytes do not match uploaded bytes'}
        } finally {$response.Dispose()}
    } finally {$request.Dispose()}
    $null=Api GET "/api/v1/files/$($file.id)" $null $professorToken 404
    $null=Api GET '/api/v1/files?size=51' $null $studentToken 400
    $fileNotice=Wait-Notification $studentToken FILE_UPLOADED $file.filename
    $null=Api PATCH "/api/v1/courses/$($course.id)/status" @{status='CANCELLED'} $professorToken
    $null=Wait-Notification $studentToken COURSE_CANCELLED $title
    $deadline=[DateTime]::UtcNow.AddSeconds(90)
    do {
        $mail=@(Api GET '/api/v1/notifications?size=50' $null $studentToken | Where-Object {$_.id -eq $fileNotice.id})
        if($mail.Count -gt 0 -and $mail[0].emailSentAt){break}
        if([DateTime]::UtcNow -ge $deadline){throw 'SMTP delivery did not complete (check notification-service logs and Mailpit)'}
        Write-Host 'WAIT: email delivery';Start-Sleep -Seconds 3
    } while($true)
    Write-Host 'Notifications: enrollment, file upload and cancellation available in API; email delivered'
    $null=Api DELETE "/api/v1/files/$($file.id)" $null $studentToken 204
    Assert-Topics
    if($ExerciseFailure){
        try {
            docker compose stop kafka-3
            if($LASTEXITCODE -ne 0){throw 'Cannot stop broker'}
            $probe=Upload-Probe $studentToken "broker-down-$suffix.txt"
            $null=Wait-Notification $studentToken FILE_UPLOADED $probe.filename
            Write-Host 'Broker failure: one broker is down, replicated delivery still works'
        } finally {docker compose start kafka-3}
        try {
            docker compose stop notification-service
            if($LASTEXITCODE -ne 0){throw 'Cannot stop notification consumer'}
            $queued=Upload-Probe $studentToken "consumer-down-$suffix.txt"
        } finally {docker compose start notification-service}
        $null=Wait-Notification $studentToken FILE_UPLOADED $queued.filename
        Write-Host 'Consumer recovery: notification delivered after consumer restart'
        $null=Api DELETE "/api/v1/files/$($probe.id)" $null $studentToken 204
        $null=Api DELETE "/api/v1/files/$($queued.id)" $null $studentToken 204
    }
    Write-Host 'Laboratory 4 verification passed'
} finally {$http.Dispose()}
