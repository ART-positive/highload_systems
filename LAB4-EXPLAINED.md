# Лабораторная 4: разбор для защиты

## Отметка уведомления прочитанным

`PATCH /api/v1/notifications/{id}/read` отмечает личное уведомление прочитанным.
`id` — UUID уведомления, а не номер пользователя. Тело запроса не требуется.

Путь: `NotificationController.read` → `NotificationService.markRead` →
`JdbcNotificationStore.markRead`. Контроллер получает ID пользователя из JWT, поэтому
нельзя передать чужой ID пользователя в запросе и выдать себя за него.

```sql
UPDATE notification SET read_at=COALESCE(read_at,now())
WHERE id=? AND recipient_id=?;
```

Первый вызов записывает время; повторный сохраняет первое время благодаря COALESCE.
Успех — 204 без тела. Чужой или отсутствующий UUID — 404. Без JWT — 401.
GET личного списка возвращает `readAt=null` до вызова и дату после него.
Это состояние интерфейса: операция не удаляет уведомление, не меняет offset Kafka
и не отменяет отправку email. Прочтение письма в Gmail не меняет `readAt`.

## Как работает Kafka в этом проекте

Kafka — отдельный кластер, хранящий журнал событий. Приложение публикует факт уже
произошедшего действия. Потребитель читает его позже, независимо от HTTP-запроса.

| Понятие | Наш пример |
|---|---|
| Producer | JdbcOutboxPublisher и ReactiveOutboxPublisher |
| Broker | kafka-1, kafka-2, kafka-3: отдельные процессы Kafka |
| Topic | user-events, course-events, file-events, events.DLT |
| Partition | У каждого нашего топика 3 части журнала |
| Offset | Позиция записи внутри одной партиции; не глобальный ID события |
| Key | recipientId в виде строки; один ключ направляется в одну партицию при неизменной конфигурации |
| Consumer | NotificationListener |
| Consumer group | notifications-v1: одна логическая подписка сервиса уведомлений |
| Replica | Копия партиции на другом брокере; у нас replication.factor=3 |
| Leader | Брокер, обслуживающий запись в данную партицию |
| ISR | Реплики, синхронизированные с лидером |
| KRaft | Три controller-процесса в тех же контейнерах; кворум хранит метаданные кластера |

Партиции нужны для параллельного чтения и распределения нагрузки. Реплики нужны для
сохранности и доступности данных. Это разные механизмы: три партиции — не три копии.
Репликация 3 означает три копии всего, включая лидера.

`acks=all` требует подтверждения от текущих ISR; `min.insync.replicas=2`
не позволяет подтвердить запись, если синхронных реплик меньше двух.
При отказе одного брокера кластер может продолжить работу после выбора лидеров
и обновления ISR. При двух отказах запись с такими настройками недоступна,
а наши исходящие события остаются в outbox. Копии на одном компьютере защищают
от отказа отдельного процесса, но не всего компьютера.

В группе одна партиция назначается одному consumer одновременно. Дополнительный
экземпляр notification-service в той же группе разделил бы чтение; отдельная группа
имела бы собственную позицию и получала события независимо. SMTP-worker пока рассчитан
на один экземпляр — для его масштабирования нужны блокировки заданий.

Порядок существует внутри партиции. Единого порядка между партициями и топиками нет.
Даже один recipientId не задаёт порядка между user-events и file-events.
После чтения запись не удаляется: Kafka хранит её по политике retention.

## Полный путь: студент загрузил файл

```mermaid
sequenceDiagram
    participant C as Клиент
    participant G as Gateway
    participant F as File Service
    participant D as File DB
    participant K as Kafka
    participant N as Notification Service
    participant ND as Notification DB
    participant M as Основной SMTP / Gmail
    participant MP as Локальный Mailpit
    C->>G: POST /api/v1/files + JWT
    G->>F: Запрос + доверенный gateway-заголовок
    F->>D: Транзакция: файл + metadata + event_outbox
    D-->>F: Commit
    F-->>C: 201 через Gateway
    F->>K: Publisher позже отправляет FILE_UPLOADED
    K-->>F: Подтверждение записи
    F->>D: published_at = now()
    K->>N: NotificationListener.receive(payload)
    N->>ND: Транзакция: processed_event + notification
    N-->>K: Listener завершился успешно; offset подтверждается
    N->>ND: Email-worker выбирает ожидающие письма
    N->>M: SMTP send
    N->>ND: email_sent_at = now()
    opt MAILPIT_COPY_ENABLED
        N->>MP: Независимая SMTP-копия
        N->>ND: mailpit_sent_at = now()
    end
    C->>G: GET /api/v1/notifications
    G->>N: Получить личный список
    N-->>C: Список из Notification DB через Gateway
```

Файл сохраняется без синхронного обращения к сервису уведомлений. Kafka может
быть выключена в момент загрузки: событие уже лежит в PostgreSQL рядом с файлом.
После восстановления publisher повторит отправку.

Из курсов аналогично приходят ENROLLED, ENROLLMENT_DROPPED, GRADE_ASSIGNED,
COURSE_CANCELLED. Отмена курса создаёт отдельное событие для каждого адресата.
HTTP-вызовы Feign для актуальной проверки пользователя сохранились через Gateway;
уведомления и справочник контактов работают через Kafka, без HTTP-вызова другой БД.

## Почему at least once

Наши PostgreSQL, Kafka и SMTP не участвуют в общей атомарной транзакции.

1. Kafka приняла событие, но приложение завершилось до commit `published_at`.
   В outbox осталась неотправленная строка. После запуска отправится тот же eventId.
2. Consumer сохранил notification, но завершился до подтверждения offset Kafka.
   После восстановления Kafka отдаст запись повторно.

Поэтому обработка допускает повторы. Это не расписание «обязательно отправлять дважды».
Обычно событие проходит один раз; повтор становится возможен при сбое или replay.
`enable.idempotence=true` защищает от части повторов транспортных retries producer,
но не связывает отдельные транзакции PostgreSQL, Kafka и SMTP и не отменяет два окна выше.

В JdbcNotificationStore.accept сначала выполняется
`INSERT INTO processed_event(id) ... ON CONFLICT DO NOTHING`. Если eventId уже
встречался, обработка заканчивается. Маркер и notification создаются в одной
транзакции: нельзя сохранить маркер, потеряв само уведомление из-за rollback.
Идентичность определяется eventId, не совпадением текста.

Нельзя обещать бесконечную доставку любого сообщения: некорректные события после
двух повторов отправляются в DLT; действуют retention, доступность хранилищ и
восстановление сервисов. DLT нужно проверять, устранять причину и повторять обработку.

### Показать повторную отправку

Выберите уже доставленное FILE_UPLOADED в Kafka UI и скопируйте его eventId.
Это лабораторный replay одного события, имитирующий потерю отметки отправки.

```powershell
$eventId = 'ВСТАВЬТЕ-UUID-ИЗ-СООБЩЕНИЯ'
docker compose exec -T notification-db psql -U notification_app -d notifications -c "SELECT id,type,read_at,email_sent_at FROM notification WHERE id='$eventId';"
docker compose exec -T file-db psql -U file_app -d files -c "UPDATE event_outbox SET published_at=NULL WHERE id='$eventId';"
```

Через несколько секунд обновите Messages в file-events. Появится ещё одна запись
с тем же eventId, но новым offset. Повторите первый SELECT: уведомление осталось
одно, прежние read_at/email_sent_at сохранились. Это контролируемая проверка replay
и дедупликации; остановка одного брокера отдельно демонстрирует отказоустойчивость.

Можно также в Kafka UI через Produce Message отправить копию исходного JSON
в тот же топик и с тем же ключом. Не генерируйте новый eventId: тогда это другое событие.

## Уведомление и письмо — разные состояния

Notification DB хранит:

| Таблица/поле | Назначение |
|---|---|
| notification | Личные уведомления для REST API |
| notification.read_at | Когда пользователь отметил уведомление прочитанным |
| notification.email_sent_at | SMTP-сервер принял письмо; это не подтверждение попадания во входящие или прочтения |
| notification.mailpit_sent_at | Mailpit принял независимую локальную копию письма |
| notification.email_attempts | Число зарегистрированных неуспешных отправок |
| notification.next_attempt_at | Когда повторять SMTP после ошибки |
| processed_event | EventId уже обработанных событий |
| user_contact | Локальная копия userId/email, обновляемая из user-events |

USER_CHANGED содержит email, но не пароль. В курсовом/файловом событии email может
быть null: Notification Service берёт адрес из своего user_contact. Не требуется
Feign-запрос к пользователям для каждого письма. Старое контактное событие не
перезаписывает новое: сравнивается occurredAt.

Если контакт пришёл позже уведомления, список API уже работает, а письмо ждёт email.
Список писем выбирается каждые 5 секунд, максимум 20 за проход.
При успехе сохраняется email_sent_at. При ошибке растёт email_attempts,
next_attempt_at переносится на 30 секунд вперёд. SMTP имеет сетевые таймауты 3 секунды.
Проверка health почты отключена: недоступный SMTP не должен отключать личный список.

При MAILPIT_COPY_ENABLED=true есть два независимых получателя доставки: основной SMTP
и локальный Mailpit. У каждого своя отметка в БД. Например, если основной SMTP недоступен,
копия всё равно сохраняется локально; при следующем проходе повторяется только основная
доставка. Если упал Mailpit после успешной основной отправки, повторяется только копия.
Один next_attempt_at задаёт задержку повтора; email_attempts учитывает ошибки обоих SMTP-каналов.
Ранее успешно доставленные события Kafka не создают новые уведомления. Но впервые включённая
локальная копия может скопировать старые уведомления в Mailpit, не повторяя основной SMTP.

SMTP и PostgreSQL тоже не атомарны. Если SMTP принял письмо, а запись email_sent_at
не сохранилась, возможна повторная отправка. Дедупликация Kafka не устраняет это
отдельное окно между SMTP и БД. В штатном replay уже обработанного eventId новое
уведомление и новое письмо не создаются.

## Kafka UI

```powershell
docker compose --profile tools up -d kafka-ui
```

Открыть http://localhost:8090. Это Kafbat UI, отдельный диагностический сервис,
доступный только на loopback-порту компьютера. Бизнес-API остаётся за Gateway.

1. Выбрать кластер course-management.
2. Brokers: три брокера, контроллер, состояние.
3. Topics: наши четыре топика; __consumer_offsets — служебный топик Kafka.
4. file-events → Messages: сообщения о файлах. При необходимости выбрать Earliest
   и запустить получение сообщений. Загрузить файл через Swagger и обновить список.
5. В сообщении смотреть key, partition, offset, eventId, type, recipientId, occurredAt.
6. Partitions: leader, replicas, ISR. При здоровом кластере все три реплики в ISR.
7. Consumers → notifications-v1: назначенные партиции и lag.
   Lag=0 — нет отставания от конца журнала, но это не отчёт об успешной SMTP-доставке:
   ошибки listener могут быть перенесены в DLT, email обрабатывается отдельно.
8. events.DLT → Messages: сообщения, которые не удалось штатно обработать.

`CURRENT-OFFSET` — следующая подтверждённая позиция чтения;
`LOG-END-OFFSET` — следующая позиция записи; разница — lag.
Из консольного consumer выходят Ctrl+C: ожидание новых записей после истории нормально.
Свой консольный consumer не читает «вместо» notifications-v1 без явного указания этой группы.

## Все письма на Gmail

Для получения на Gmail нужен реальный SMTP: Mailpit только перехватывает письма локально.
Настройки ниже используют ваш Gmail и как отправителя, и как получателя-перенаправление.

1. Включить двухэтапную аутентификацию Google.
2. Открыть https://myaccount.google.com/apppasswords и создать пароль приложения.
3. Локально открыть `notepad .env`. Обычный пароль Google не использовать и в чат не отправлять.
4. Добавить/изменить настройки, заменив только значение SMTP_PASSWORD:

```dotenv
SMTP_HOST=smtp.gmail.com
SMTP_PORT=587
SMTP_USERNAME=artem2335235@gmail.com
SMTP_PASSWORD=ПАРОЛЬ_ПРИЛОЖЕНИЯ_БЕЗ_ПРОБЕЛОВ
SMTP_AUTH=true
SMTP_TLS=true
MAIL_FROM=artem2335235@gmail.com
MAIL_REDIRECT_TO=artem2335235@gmail.com
MAILPIT_COPY_ENABLED=true
```

Применить настройки к собранному сервису уведомлений и дать ему выход в интернет:

```powershell
docker compose -f docker-compose.yml -f docker-compose.smtp.yml up -d --no-deps notification-service
```

После запуска загрузить новый файл через Swagger любым пользователем.
Личное уведомление появится у этого пользователя, письмо — на вашем Gmail и в Mailpit.
Проверить emailSentAt в GET уведомлений, Gmail (включая Спам) и при проблеме
`docker compose logs --tail 100 notification-service`.
Уже успешно отправленные в Mailpit письма автоматически в Gmail не пересылаются.

В локальном .env уже задан MAIL_REDIRECT_TO по вашему выбору; SMTP-пароль пользователь
задаёт самостоятельно. Реальная Gmail-доставка без него не включается.
Для отправки только в Mailpit задать MAILPIT_COPY_ENABLED=false,
удалить SMTP_HOST/PORT/USERNAME/PASSWORD/AUTH/TLS и MAIL_FROM, оставить
MAIL_REDIRECT_TO по желанию, затем `docker compose up -d notification-service`.

## Карта новых классов

Пути ниже указаны относительно корня проекта.

### messaging/src/main/java/ru/itmo/courses/events

| Класс/интерфейс | Ответственность |
|---|---|
| domain/IntegrationEvent | Неизменяемый контракт версии 1: UUID, тип, адресат, email, сообщение, время; проверка обязательных полей |
| application/EventOutbox | Выходной порт append: use case сохраняет событие, не зная о KafkaTemplate/JDBC |
| adapter/EventJson | JSON-сериализация и обратный разбор события |
| adapter/JdbcEventOutbox | INSERT в outbox через JdbcTemplate; требует активную транзакцию |
| adapter/JdbcOutboxPublisher | Каждые 2 секунды до 50 строк с FOR UPDATE SKIP LOCKED; отправка в Kafka, ожидание ack до 5 секунд, затем published_at |
| adapter/MessagingConfiguration | Топики 3×3, minISR=2, scheduling, два повтора listener с интервалом 1 секунда и DLT |

Publisher держит транзакцию и блокировки выбранных строк до подтверждения отправки.
SKIP LOCKED позволяет другим обработчикам не ждать занятых строк. Новые бизнес-операции
вставляют свои строки, не ожидая сеть Kafka. При сбое отметка отправки не ставится.
Producer factory сбрасывается после ошибки, чтобы последующая попытка создала соединения заново.

### services/notification-service/src/main/java/ru/itmo/courses

| Класс/интерфейс | Ответственность |
|---|---|
| NotificationServiceApplication | Запуск Spring Boot и поиск компонентов |
| notification/domain/Notification | Record состояния личного уведомления; паролей нет |
| notification/application/NotificationService | Use cases: принять событие, получить список, отметить прочтение, доставить почту |
| notification/application/NotificationStore | Выходной порт хранилища, включая PendingMail — данные для отправки |
| notification/application/MailDelivery | Порт отправки письма, не привязанный к JavaMailSender |
| notification/adapter/NotificationController | REST, JWT principal, пагинация; JDBC-вызовы перенесены в boundedElastic |
| notification/adapter/NotificationListener | @KafkaListener трёх топиков и @Scheduled для email-worker |
| notification/adapter/JdbcNotificationStore | SQL и транзакционная дедупликация, контактный справочник, состояния писем |
| notification/adapter/NotificationAdapters | Связывает порты и реализации; создаёт отдельные mailDelivery и mailpitDelivery; применяет MAIL_REDIRECT_TO к обеим копиям |
| notification/adapter/ApiDocumentation | Общий bearerAuth и относительный URL для Swagger за Gateway |

### services/file-service/src/main/java/ru/itmo/courses

| Класс/интерфейс | Ответственность |
|---|---|
| FileServiceApplication | Запуск файлового сервиса |
| file/domain/FileMetadata | UUID, владелец, имя, тип, размер, время |
| file/domain/StoredFile | Метаданные и исходные байты |
| file/application/FileStore | Порт сохранения/поиска/удаления файлов |
| file/application/FileService | Лимит 5 МиБ, проверка имени и владельца, событие FILE_UPLOADED |
| file/adapter/JdbcFileStore | SQL к собственной PostgreSQL; контент в bytea |
| file/adapter/FileController | Multipart, ограничение буфера, освобождение DataBuffer, download с attachment, обработка 413 |
| file/adapter/FileConfiguration | Транзакционные границы upload/delete; файл и outbox коммитятся вместе |
| file/adapter/ApiDocumentation | Схема JWT в OpenAPI |

### Добавления в user-service

| Класс/интерфейс | Ответственность |
|---|---|
| user/application/UserEvents | Реактивный порт changed(user) |
| user/adapter/ReactiveUserOutbox | Сохраняет USER_CHANGED через DatabaseClient в транзакции пользователя |
| user/adapter/ReactiveOutboxPublisher | Аналог JDBC publisher, но чтение/UPDATE через R2DBC и TransactionalOperator; блокирующий Kafka send вынесен в boundedElastic |
| user/adapter/R2dbcUserRepository | Реализация чистого порта UserRepository; SQL, mapping, Entity validation |
| user/adapter/UserUseCases | Создание use cases, PasswordHash/TokenIssuer и реактивных транзакционных прокси |
| user/application/LoginService | Проверяет учётные данные и активность, выдаёт JWT через порт |
| user/application/PasswordHash | Порт encode/matches; реализация использует BCrypt |
| user/application/TokenIssuer | Порт выдачи токена без зависимости use case от Spring Security |

ReactiveOutboxPublisher блокирует только поток планировщика в конце операции,
а не Netty event loop HTTP-запроса. Пароли не входят ни в USER_CHANGED, ни в DTO уведомлений.

### Clean Architecture: common и course-service

| Класс/интерфейс | Ответственность |
|---|---|
| common/application/Actor | Порт текущего пользователя и проверки роли/владения |
| common/security/SpringActor | Адаптер порта к Spring Security |
| common/application/PageQuery, PageResult | Пагинация без Spring Data Pageable/Page во внутренних слоях |
| common/security/UseCaseTransactions | Оборачивает use case транзакционным Spring proxy; пишущие методы задаются в конфигурации |
| common/exception/ForbiddenException, UnauthorizedException | Ошибки доступа без зависимости use case от Spring HTTP |
| common/config/UseCaseConfiguration в course-service | Собирает CourseService, EnrollmentService и ProgramService с портами и транзакциями |
| course/application/UserDirectoryPort | Порт синхронной проверки пользователя; реализация Feign остаётся снаружи |
| CourseJpaRepository, EnrollmentJpaRepository, ProgramJpaRepository | Spring Data JPA интерфейсы в adapter-пакетах |
| JpaCourseStore, JpaEnrollmentStore, JpaProgramStore | Реализации чистых портов хранения; преобразование страниц и делегирование JPA |

Существующие CourseService/EnrollmentService/UserService теперь добавляют события
в ту же локальную транзакцию, которая меняет бизнес-данные. Spring/JPA-аннотации
убраны из внутренних моделей и use cases; ORM-сопоставление находится в META-INF/orm.xml.

### Проверки

| Тест | Что доказывает |
|---|---|
| ArchitectureTest | Внутренние слои не импортируют Spring/JPA/Kafka/Feign/JDBC/R2DBC |
| OutboxIT | Требование транзакции, rollback, отсутствие отметки при ошибке Kafka и отметка только после ack |
| KafkaDeliveryIT | Настоящие Kafka+PostgreSQL: повторный eventId даёт одну notification; некорректный JSON попадает в DLT |
| NotificationServiceIT | Приватность, mark read, задержка контакта, SMTP retry, устаревший контакт, отсутствие повторной штатной отправки |
| NotificationAdaptersTest | Обычный адресат и перенаправление всей почты с сохранением исходного адресата в тексте |
| FileServiceIT | Байты upload/download, размер, владельцы, пагинация, rollback файла и outbox |

### Служебные файлы

- `docker-compose.yml`: три брокера, Kafka UI (профиль tools), Mailpit, новые сервисы/БД/тома.
- `docker-compose.smtp.yml`: совместимость прежних команд; сеть public для SMTP теперь есть и у notification-service в базовом Compose.
- `config-repo/application.yml`: Kafka serializers, acks, idempotence, consumer ack-mode.
- `config-repo/notification-service.yml`: JDBC, SMTP, таймауты, перенаправление.
- `config-repo/api-gateway.yml`: маршруты новых API и спецификаций Swagger.
- `V2__event_outbox.sql` у курсов / `V3__event_outbox.sql` у пользователей: очередь исходящих событий.
- `V1__notifications.sql`: notification, processed_event, user_contact.
- `V2__mailpit_delivery.sql`: отдельная отметка доставки локальной копии mailpit_sent_at.
- `V1__files.sql`: файлы, metadata и outbox.
- `scripts/verification-api.ps1`: общий HTTP-клиент и вход для проверок.
- `scripts/set-gmail-smtp-route.ps1`: необязательные временные Windows-маршруты к SMTP Gmail в обход VPN; нужны права администратора, есть -Remove.
- `scripts/verify-lab4.ps1`: сквозной сценарий; -ExerciseFailure временно останавливает брокер/consumer и восстанавливает их в finally.
- `.env`: локальные значения; игнорируется Git. `.env.example`: шаблон без секретов.

## Источники

- [Kafka: delivery semantics](https://kafka.apache.org/44/design/design/)
- [Kafbat UI: установка](https://ui.docs.kafbat.io/overview/getting-started)
- [Gmail SMTP и STARTTLS](https://developers.google.com/workspace/gmail/imap/imap-smtp)
- [Google: пароли приложений](https://support.google.com/mail/answer/185833?hl=ru)
