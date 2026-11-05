# Лабораторная №3: запуск и защита

## 1. Запуск (Windows PowerShell)

Нужен запущенный Docker Desktop с Linux-контейнерами. Откройте PowerShell в корне проекта.

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\init-gateway-secrets.ps1
$env:COMPOSE_BAKE = 'false'
$env:GATEWAY_PORT = '18080'
docker compose up -d --build --wait --wait-timeout 240
docker compose ps
```

Все контейнеры должны быть `healthy`. Генератор сохраняет случайные секреты и пароль первого
супервайзера в `.env`, который не попадает в Git. Существующие значения не перезаписываются.
Первый супервайзер: email из `BOOTSTRAP_EMAIL`, по умолчанию `supervisor@example.org`.
Пароль — `BOOTSTRAP_PASSWORD` из `.env`. Супервайзер создаётся автоматически только если
в БД ещё нет пользователя с ролью SUPERVISOR. Перезапуск не меняет его пароль.

Swagger: http://localhost:18080/swagger-ui/index.html
В Swagger выберите документацию пользователей, вызовите POST /api/v1/auth/login,
скопируйте accessToken, нажмите Authorize и вставьте токен без слова Bearer.
Swagger сохраняет авторизацию при обновлении страницы и переключении описаний API:
в Gateway включено `springdoc.swagger-ui.persist-authorization=true`, а обе спецификации
используют одну схему `bearerAuth`. Для смены пользователя нажмите Authorize → Logout
и введите новый JWT. Сохранение в браузере не продлевает срок действия токена.

Остановить приложения (данные сохраняются):

```powershell
docker compose down
```

Не используйте `down -v`, если нужно сохранить базы. Изменения структуры применяет Flyway.

## 2. Проверка одной командой

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\verify-lab3.ps1 -BaseUrl http://localhost:18080
```

Скрипт читает пароль супервайзера из `.env`, входит, создаёт тестовых преподавателя,
студента и администратора с уникальными email. Токены и пароли не печатает.
Проверяет 401 без JWT/с повреждённым JWT, неверный пароль, 403 при создании пользователей
студентом и администратором, запрет самостоятельного повышения роли, создание курса
преподавателем, открытие набора, запись студента только от своего имени, фильтрацию своих
зачислений и установку пароля только супервайзером. Создание курса и запись студента проверяют
настоящий путь Feign → Gateway → User Service с передачей JWT.
В конце отменяет зачисление и курс. Тестовые пользователи и история остаются в БД.
Повторный запуск безопасен благодаря уникальным email.

Успех: `Laboratory 3 verification passed`.
После первой регистрации Gateway в Eureka некоторые операции могут временно получать 503:
скрипт ждёт обновления реестра и восстановления Circuit Breaker.
При ожидании скрипт печатает причину 503 и оставшееся время. Ошибки 400/401/403 не повторяет.
В Compose Gateway регистрируется в Eureka по имени `api-gateway`: оно разрешается Docker DNS
в адрес внутренней сети. Автоматический выбор IP при двух сетевых интерфейсах мог бы выбрать
внешний адрес, недоступный Course Service.

Генератор секретов не печатает пароли. Чтобы увидеть собственный пароль супервайзера,
откройте `notepad .env` и найдите `BOOTSTRAP_PASSWORD`. Это локальный файл, не GitHub.

## 3. Ручные команды

Один раз прочитайте локальные настройки и войдите:

```powershell
$settings = @{}
Get-Content .env | ForEach-Object { if ($_ -match '^([A-Z_]+)=(.*)$') { $settings[$Matches[1]] = $Matches[2] } }
$email = if ($settings['BOOTSTRAP_EMAIL']) { $settings['BOOTSTRAP_EMAIL'] } else { 'supervisor@example.org' }
$login = @{email=$email; password=$settings['BOOTSTRAP_PASSWORD']} | ConvertTo-Json
$token = (Invoke-RestMethod 'http://localhost:18080/api/v1/auth/login' -Method Post -ContentType 'application/json' -Body $login).accessToken
$headers = @{Authorization="Bearer $token"}
```

Повторяемый запрос с JWT (200):

```powershell
Invoke-RestMethod 'http://localhost:18080/api/v1/courses' -Headers $headers
```

Тот же запрос без JWT (401):

```powershell
Invoke-RestMethod 'http://localhost:18080/api/v1/courses'
```

Создание пользователя супервайзером (201; email должен быть уникальным):

```powershell
$body = @{fullName='Student';email="student-$([guid]::NewGuid().ToString('N'))@example.org";role='STUDENT';active=$true;password='StudentPassword123!'} | ConvertTo-Json
$student = Invoke-RestMethod 'http://localhost:18080/api/v1/users' -Method Post -Headers $headers -ContentType 'application/json' -Body $body
```

Получите JWT студента и попробуйте создать пользователя с этим JWT — получите 403:

```powershell
$studentLogin = @{email=$student.email;password='StudentPassword123!'} | ConvertTo-Json
$studentToken = (Invoke-RestMethod 'http://localhost:18080/api/v1/auth/login' -Method Post -ContentType 'application/json' -Body $studentLogin).accessToken
Invoke-RestMethod 'http://localhost:18080/api/v1/users' -Method Post -Headers @{Authorization="Bearer $studentToken"} -ContentType 'application/json' -Body $body
```

Пароль передаётся только при входе, создании и установке пароля. В ответах пользователей,
списках, ошибках и JWT нет ни пароля, ни хэша. DTO входа скрывает пароль при сериализации
и в toString. Для реального сетевого развёртывания используйте HTTPS.

## 4. Автоматические тесты

Для локального Maven нужны Java 25 и Docker Desktop; Maven скачает wrapper.

```powershell
.\mvnw.cmd -B -ntp verify
```

JUnit Jupiter + Testcontainers поднимают отдельные PostgreSQL. Данные приложения не трогают.
Проверяются бизнес-логика, транзакции, JWT, BCrypt, 401/403, ограничения владельца,
невозможность повысить свою роль, отсутствие пароля в ответах. JaCoCo проверяет покрытие.
Память каждой тестовой JVM ограничена 512 МБ в Maven-конфигурации.
Отчёты: services/user-service/target/site/jacoco/index.html и
services/course-service/target/site/jacoco/index.html.
GitHub Actions запускает Maven verify и сценарий verify-lab3.ps1.
Скрипты demo.ps1 и verify-lab2.ps1 относятся к старому API без JWT; для лабораторной 3
используйте verify-lab3.ps1.

## 5. Роли

| Роль | Доступ |
|---|---|
| SUPERVISOR | Создание, изменение, удаление пользователей, установка паролей; все бизнес-операции |
| ADMIN | Каталог и образовательные программы; создание пользователей запрещено |
| PROFESSOR | Создание курсов от своего имени; изменение своих курсов; оценки на своих курсах; список зачислений с обязательным своим courseId |
| STUDENT | Чтение каталога; запись и отказ только от своего имени; чтение только своих зачислений |

Все пользователи могут читать каталог и сведения о пользователе по ID (без пароля).
Изменение пользователей доступно только супервайзеру, поэтому передать себе роль в PUT нельзя.
Студенту параметр studentId в списке зачислений автоматически задаётся из JWT;
явный чужой studentId даёт 403. Преподаватель не может изменить чужой курс, даже зная ID.

## 6. Изменения в коде

- common/security/JwtTokens: подпись HS256, issuer, срок JWT 15 минут, ID в sub, роли в roles.
  15 минут — выбранный срок, не требование ТЗ и не значение по умолчанию Spring.
  В коде это `now.plusSeconds(900)`; AuthController возвращает тот же срок в `expiresIn`.
  Короткий срок ограничивает время использования украденного JWT и устаревших прав.
  После истечения нужно снова вызвать login. Refresh-токены в этой лабораторной не реализованы.
- common/security/ApiSecurityConfiguration: Spring Security WebFlux, stateless Bearer JWT,
  разрешения HTTP-методов, ответы 401/403, отключение session/basic/form и CSRF для Bearer API.
- common/security/CurrentUser: текущий ID, роль и проверка владельца в JPA-сервисах.
- user/auth/AuthController: вход по email и BCrypt.matches, без открытой регистрации.
- user/auth/CredentialsConfiguration: PasswordEncoder и первоначальный супервайзер.
- CreateUserRequest: отдельный DTO с паролем; UserRequest остаётся DTO обновления без пароля.
- UserResponse не содержит пароля; AppUser.passwordHash помечен JsonIgnore.
- V2__add_credentials.sql: роль SUPERVISOR и столбец password_hash; прежняя миграция не меняется.
- PUT /api/v1/users/{id}/password: установка пароля супервайзером, 204 без тела.
- BlockingExecutor переносит SecurityContext из Reactor в поток JPA и очищает ThreadLocal в finally.
- Feign RequestInterceptor передаёт исходный Authorization в Gateway; роли не подменяются служебной ролью.
- CourseService и EnrollmentService проверяют владельца до изменения данных.
- Gateway проверяет JWT и маршрутизирует /api/v1/auth/** в User Service.
- Служебные X-Gateway-Token/X-Service-Token сохраняются: JWT не позволяет обойти Gateway.
- Swagger получил bearerAuth и кнопку Authorize; обновлены Compose, генератор секретов и CI.

## 7. Существующая база и ограничения

У записей из лабораторной 2 пароля не было: миграция оставляет password_hash=NULL,
поэтому войти ими нельзя, пока супервайзер не установит пароль через PUT /users/{id}/password.
Новые пароли всегда сохраняются как BCrypt-хэши. Публичного способа создать супервайзера нет.
JWT действителен 15 минут (плюс стандартный допуск времени при проверке). Роли и active
проверяются при входе; уже выданный JWT не отзывается мгновенно при деактивации,
смене роли или пароля. После истечения нужно войти повторно. Refresh-токенов и blacklist нет.
При локальном запуске используйте scripts/start-local-service.ps1: он загружает JWT_SECRET
и нужные служебные ключи из .env. Config Server и Eureka запускаются как в лабораторной 2.
