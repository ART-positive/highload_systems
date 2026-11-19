# Лабораторная №4 — Kafka, уведомления и файлы

## Быстрый запуск

Нужен Docker Desktop с Linux-контейнерами. Откройте PowerShell в папке проекта.
Первый запуск скачивает образы, поэтому может занимать несколько минут.

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\init-gateway-secrets.ps1
$env:COMPOSE_BAKE = 'false'
$env:GATEWAY_PORT = '18080'
docker compose up -d --build --wait --wait-timeout 360
docker compose ps -a
```

У приложений и брокеров ожидается `healthy`. Контейнеры `kafka-storage-init` и `kafka-init`
одноразовые: нормальное состояние — `Exited (0)`.
Имя Compose-проекта `course-management-lab2` сохранено для совместимости с существующими томами.
Пароли и данные предыдущих лабораторных сохраняются. Не выполняйте `down -v` для обычного перезапуска.

- Swagger всех четырёх бизнес-сервисов: http://localhost:18080/swagger-ui/index.html
- Письма в локальном Mailpit: http://localhost:8025
- Kafka UI: http://localhost:8090 (отдельно запустить `docker compose --profile tools up -d kafka-ui`).
- Супервайзер: `BOOTSTRAP_EMAIL` (по умолчанию `supervisor@example.org`) и
  `BOOTSTRAP_PASSWORD` в `.env`. Посмотреть локально: `notepad .env`.
- Генератор дописывает ключи файлового и notification-сервиса; старые ключи не меняет.

Для локальной панели Eureka отдельно включите диагностический порт:

```powershell
docker compose -f docker-compose.yml -f docker-compose.eureka.yml up -d --no-deps discovery-server
```

Панель: http://localhost:8761/ . Реестр для API: http://localhost:8761/eureka/apps .
Порт опубликован только на 127.0.0.1. Для возврата к обычной конфигурации:
`docker compose up -d --no-deps discovery-server`.

Рекомендуется дать Docker не менее 8 ГБ памяти и запускать Maven-тесты последовательно со сборкой/полным стеком: работают три брокера, семь Java-приложений,
четыре PostgreSQL и Mailpit. Память Maven при Docker-сборке ограничена 512 МБ;
число внутренних Kafka-партиций и размер индексов уменьшены для учебного кластера.
На уже созданных томах число партиций __consumer_offsets остаётся прежним. Три брокера находятся на одной машине: это демонстрация отказа
процесса/контейнера, а не защита от отказа всего компьютера.

## Проверки одной командой

Проверка JWT и ролей из лабораторной 3:

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\verify-lab3.ps1 -BaseUrl http://localhost:18080
```

Новые функции: файлы, личные уведомления, SMTP и параметры топиков:

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\verify-lab4.ps1 -BaseUrl http://localhost:18080
```

Расширенная проверка: временно остановить брокер, затем потребителя уведомлений:

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\verify-lab4.ps1 -BaseUrl http://localhost:18080 -ExerciseFailure
```

Скрипт создаёт собственных пользователей с уникальными email и курс. Email студента выводится
в консоль; пароль этих демонстрационных пользователей — `Lab4Password123!`. Он проверяет зачисление,
доставку уведомлений, отметку прочтения и запрет доступа к чужим уведомлениям. Загружает файл,
сравнивает скачанные байты, проверяет отсутствие доступа другого пользователя и лимит страницы.
Затем отменяет курс и ждёт уведомление и письмо. Тестовые файлы удаляются; пользователи и история
зачислений/отмен остаются. Повторный запуск безопасен благодаря уникальным именам.
Сценарии отказа восстанавливают остановленные контейнеры в `finally`.
Успех: `Laboratory 4 verification passed`.

Предыдущие `verify-lab2.ps1`/`verify-gateway-isolation.ps1` рассчитаны на старые семь контейнеров.
Для четвёртой лабораторной используйте новые проверки. Бизнес-сервисы по-прежнему доступны
клиентам только через Gateway; Mailpit — отдельный диагностический интерфейс для просмотра писем.

## Демонстрация через Swagger

1. Войдите через `POST /api/v1/auth/login`. В `Authorize` вставьте `accessToken` без `Bearer`.
   Авторизация сохраняется при обновлении и переключении документации.
2. Для простого показа войдите студентом, созданным супервайзером. В разделе **Файлы**
   выполните `POST /api/v1/files`: `Try it out` → выбрать файл → `Execute`.
   Ответ `201` содержит UUID, имя, размер и ownerId. Максимум 5 МиБ; пустой файл запрещён.
3. Скопируйте UUID и вызовите `GET /api/v1/files/{id}`: `200`, скачиваются исходные байты.
   `GET /api/v1/files` показывает только ваши файлы, максимум 50 за страницу.
4. В разделе **Уведомления** вызовите `GET /api/v1/notifications`. Через несколько секунд
   появится `FILE_UPLOADED`. Откройте Mailpit — письмо придёт на email этого пользователя.
   Если список ещё пуст, повторите GET: взаимодействие асинхронное.
5. `PATCH /api/v1/notifications/{id}/read` → `204`; повторный GET содержит `readAt`.
6. Войдите другим пользователем. Запрос чужого файла или отметка чужого уведомления → `404`.
   Сервер не раскрывает наличие чужого объекта. В личных списках чужих объектов нет.
7. Для бизнес-событий: преподаватель создаёт курс с будущей датой, открывает набор;
   студент записывается → `ENROLLED`; преподаватель отменяет курс → `COURSE_CANCELLED` всем
   записанным студентам. Оценка во время обучения создаёт `GRADE_ASSIGNED`, отказ — `ENROLLMENT_DROPPED`.

Супервайзер и администратор также видят в новых сервисах только свои файлы/уведомления:
специального обхода владельца для личного содержимого здесь нет.

## Как показать Kafka и репликацию

Описание топиков:

```powershell
docker compose exec kafka-1 /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka-1:9092 --describe
```

Для `user-events`, `course-events`, `file-events`, `events.DLT` покажите:
`PartitionCount: 3`, `ReplicationFactor: 3`, `min.insync.replicas=2`.
В каждой партиции `Replicas` и в нормальном состоянии `Isr` содержат три узла.

Просмотр сообщений (Ctrl+C завершает просмотр):

```powershell
docker compose exec kafka-1 /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka-1:9092 --topic course-events --from-beginning
```

В сообщении: eventId, version, type, recipientId, message, occurredAt. Паролей и JWT нет.
В `user-events` передаётся email для локального справочника получателей.

Отставание потребителя:

```powershell
docker compose exec kafka-1 /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka-1:9092 --group notifications-v1 --describe
```

### Один брокер остановлен

```powershell
docker compose stop kafka-3
```

Загрузите новый файл через Swagger, затем получите личное уведомление. Остались два брокера:
они обеспечивают минимальное число синхронных реплик. После проверки:

```powershell
docker compose start kafka-3
```

### Потребитель остановлен

```powershell
docker compose stop notification-service
```

Загрузите файл — `201`: файловый сервис не вызывает сервис уведомлений синхронно.
Затем:

```powershell
docker compose start notification-service
```

После запуска и регистрации повторите GET уведомлений: событие будет обработано из Kafka,
появятся уведомление и письмо. Сохранённые offsets позволяют продолжить чтение.

### Все брокеры остановлены: outbox

```powershell
docker compose stop kafka-1 kafka-2 kafka-3
```

Загрузка файла всё ещё сохраняет файл и событие в одной транзакции PostgreSQL. Проверьте очередь:

```powershell
docker compose exec file-db psql -U file_app -d files -c "SELECT topic,count(*) FROM event_outbox WHERE published_at IS NULL GROUP BY topic;"
```

Восстановите брокеры, дождитесь healthy, повторите GET уведомлений:

```powershell
docker compose start kafka-1 kafka-2 kafka-3
```

Накопленные события будут отправлены. Публикация временно удерживает блокировку выбранных строк
outbox; бизнес-операции вставляют новые строки и не ждут доступности Kafka.

### SMTP недоступен

Остановите Mailpit, загрузите файл. Личное уведомление появится, `emailSentAt=null`,
`emailAttempts` начнёт расти. После запуска Mailpit отправка повторится, задержка повтора 30 секунд:

```powershell
docker compose stop mailpit
docker compose start mailpit
```

Здесь команды выполняются с паузой между ними: загрузка файла и проверка уведомления делаются
пока Mailpit остановлен. Исходное уведомление не теряется из-за ошибки SMTP.

## Архитектура и изменения

```mermaid
flowchart LR
  Client --> Gateway
  Gateway --> Users[User Service / R2DBC]
  Gateway --> Courses[Course Service / JPA]
  Gateway --> Files[File Service / JDBC]
  Gateway --> Notifications[Notification Service / JDBC]
  Courses -->|Feign: синхронная проверка| Gateway
  Users --> UOutbox[User DB outbox]
  Courses --> COutbox[Course DB outbox]
  Files --> FOutbox[File DB outbox]
  UOutbox --> Kafka[Kafka: 3 брокера]
  COutbox --> Kafka
  FOutbox --> Kafka
  Kafka --> Notifications
  Notifications --> Inbox[Личный список в PostgreSQL]
  Notifications --> SMTP[Основной SMTP / Gmail]
  Notifications --> Mailpit[Независимая локальная копия / Mailpit]
```

**Направление зависимостей:** контроллер/адаптер → use case → выходной порт;
реализация порта зависит от порта и подключается конфигурацией. Во внутренних слоях нет
Spring, JDBC, JPA, Kafka и Feign. Reactor остаётся способом представления асинхронного результата.
Jakarta Validation используется для инвариантов данных, Lombok — для обычного Java-кода.

- `model`/`domain`: модели и инварианты. ORM-аннотаций в доменных моделях нет.
- `service`/`application`: сценарии и интерфейсы `FileStore`, `NotificationStore`, `MailDelivery`,
  `EventOutbox`, `UserEvents`, `UserDirectoryPort`, `Actor`, `PasswordHash`, `TokenIssuer`.
- `adapter`: JDBC/R2DBC, Kafka listener/publisher, SMTP, REST, реализации хранилищ.
  В старых модулях контроллеры и Feign также остаются в существующих пакетах controller/integration.
- `config`: сборка зависимостей и транзакционные прокси use cases через `UseCaseTransactions`.
  Отсутствие `@Transactional` в бизнес-классе не означает отсутствие транзакции:
  перечень пишущих методов задан в `UseCaseConfiguration`/`UserUseCases`.
- `META-INF/orm.xml`: сопоставление чистых Course/Enrollment/StudyProgram с JPA.
- Общие `PageQuery`/`PageResult` отделяют порты от Spring Data Page/Pageable.
- Вход вынесен из HTTP-контроллера в `LoginService`.
- `messaging`: общий контракт события версии 1, сериализация и адаптеры transactional outbox.
- `JdbcOutboxPublisher` и `ReactiveOutboxPublisher`: периодически выбирают неотправленные события,
  публикуют с `acks=all`, помечают отправленными только после подтверждения Kafka.
- Notification listener записывает eventId в `processed_event` в одной транзакции с уведомлением:
  повторное событие пропускается. Ошибка listener повторяется два раза; затем сообщение
  попадает в реплицированный `events.DLT`. Ошибка записи в DLT не считается успешной обработкой.
- Справочник email обновляется событиями User Service, без вызова чужой БД или Feign из email-worker.
  При запоздавшем контакте уведомление уже видно в API, а письмо ждёт получения email.
- Файлы хранятся в собственной PostgreSQL (`bytea`), вместе с метаданными. Для ограничения 5 МиБ
  это позволяет атомарно сохранить файл и событие без распределённой транзакции с диском/S3.
  Имена не используются как пути, download всегда attachment/application/octet-stream.
- Сохраняются JWT, роли, Gateway, Eureka, Config Server и Circuit Breaker.

Синхронный `requireActive` при создании курса/зачислении оставлен: разрешение операции зависит
от актуальной активности, роли пользователя и защиты ID от удаления. Асинхронная локальная
копия дала бы задержку и изменила эту гарантию. Уведомления и контактный справочник переведены
на события полностью. Не строим RPC поверх Kafka ради замены каждого HTTP-вызова.

Новые миграции: outbox у пользователей и курсов, отдельные схемы файлов и уведомлений.
Миграция пользователей создаёт контактные события для уже существующих записей без паролей.
Первоначальный супервайзер также публикует свой контакт.

## Почта на внешний SMTP

По умолчанию письма перехватывает Mailpit: во внешний интернет они не уходят.
Для настоящей отправки задайте в `.env` SMTP_HOST, SMTP_PORT, SMTP_USERNAME, SMTP_PASSWORD,
SMTP_AUTH=true, SMTP_TLS=true, MAIL_FROM. Например, для SMTP с STARTTLS на порту 587:

```dotenv
SMTP_HOST=smtp.example.org
SMTP_PORT=587
SMTP_USERNAME=your-account
SMTP_PASSWORD=your-smtp-password
SMTP_AUTH=true
SMTP_TLS=true
MAIL_FROM=your-account@example.org
```

Укажите значения своего провайдера; некоторым нужен отдельный пароль приложения.
Для внешнего SMTP запустите с дополнительной Compose-конфигурацией:

```powershell
docker compose -f docker-compose.yml -f docker-compose.smtp.yml up -d notification-service
```

Выход notification-service во внешнюю сеть включён и в базовом Compose для доставки SMTP;
дополнительный файл оставлен для совместимости старых команд. Порты сервиса наружу
не публикуются, API остаётся за Gateway. Остальные бизнес-сервисы сохраняют изолированную backend-сеть.
Для возврата только к Mailpit удалите SMTP-настройки из `.env`, задайте
`MAILPIT_COPY_ENABLED=false` и выполните
`docker compose up -d notification-service`.

Для перенаправления всех писем стенда на один адрес задайте `MAIL_REDIRECT_TO`.
Например, `MAIL_REDIRECT_TO=artem2335235@gmail.com`. Исходный получатель будет указан
в теле письма. На личные списки уведомлений и права доступа перенаправление не влияет.
Пустое значение сохраняет обычную отправку каждому пользователю.
Подробный пример Gmail и разбор кода: [LAB4-EXPLAINED.md](LAB4-EXPLAINED.md).

Чтобы письма приходили одновременно во внешний SMTP и в Mailpit, дополнительно задайте
`MAILPIT_COPY_ENABLED=true`. Основной адрес SMTP задают переменные SMTP_*, локальная
копия в Docker отправляется на `mailpit:1025`. В API `emailSentAt` отражает основной
SMTP, `mailpitSentAt` — локальную копию. Состояния сохраняются независимо: ошибка
одного канала не приводит к штатному повтору уже успешно доставленного другого канала.
При первом включении копии в Mailpit также попадут ранее сохранённые уведомления,
для которых локальная доставка ещё не отмечена. Повторной основной отправки не будет.

Если VPN блокирует SMTP, а Gmail отвечает через физическую сеть, на Windows можно
в PowerShell **от администратора** выполнить `powershell -ExecutionPolicy Bypass -File .\scripts\set-gmail-smtp-route.ps1`.
Скрипт добавляет только временные /32-маршруты к текущим IPv4-адресам smtp.gmail.com
через физический шлюз. VPN и остальные маршруты не изменяются. После перезагрузки
Windows или смены IP Gmail команду может потребоваться повторить. Отмена:
`powershell -ExecutionPolicy Bypass -File .\scripts\set-gmail-smtp-route.ps1 -Remove`.
Это дополнительная настройка компьютера для учебного стенда, а не зависимость приложения.

## Ограничения и гарантии

- Доставка событий **at least once**. Сбой между подтверждением Kafka и обновлением outbox
  может вызвать повтор, поэтому дедупликация на потребителе обязательна.
- SMTP не обеспечивает exactly once: сбой после приёма письма SMTP-сервером до сохранения
  emailSentAt может дать повторное письмо. Штатный повтор Kafka не дублирует уведомление/письмо.
- Email-worker рассчитан на один экземпляр notification-service; для горизонтального
  масштабирования отправки нужна отдельная блокировка/аренда заданий.
- Внешнего порядка между разными топиками нет. Контакт можно получить позже самого уведомления;
  старое контактное событие не затирает более новое по occurredAt.
- Outbox и processed_event пока хранят историю без автоматической очистки.
- Kafka использует PLAINTEXT внутри закрытой Docker-сети. Для внешнего кластера нужны TLS/SASL/ACL.
- Три совмещённых broker/controller — учебный KRaft-кластер, без ZooKeeper.

## Тестирование

Java 25 + Docker Desktop:

```powershell
.\mvnw.cmd -B -ntp verify
```

Интеграционные тесты используют Testcontainers PostgreSQL и настоящий KafkaContainer.
Проверяются транзакции/outbox при отказе БД, повторная доставка, DLT, задержка контакта,
SMTP-повтор, приватность файлов/уведомлений, лимиты размера, роли и существующая бизнес-логика.
ArchitectureTest проверяет отсутствие инфраструктурных импортов во внутренних слоях.
JaCoCo: services/*/target/site/jacoco/index.html. Новые сервисы также имеют порог покрытия 70%.

Проверка `clean verify` от 18.11.2026: 53 теста, без ошибок; суммарное покрытие строк
по отчётам модулей — 79,5%. User Service — 84%, Course Service — 94,8%,
Notification Service — 98%, File Service — 97,1%.

Справочные материалы: [подключение и перезапуск Kafka Producer](https://docs.spring.io/spring-kafka/reference/kafka/connecting.html),
[настройки репликации Kafka](https://kafka.apache.org/40/generated/topic_config.html).

GitHub Actions выполняет Maven verify, запуск Compose, проверки лабораторных 3 и 4 с отказами.
Для остановки с сохранением данных: `docker compose down`.
