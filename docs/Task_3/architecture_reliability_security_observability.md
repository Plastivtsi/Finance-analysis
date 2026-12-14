# Архітектура, надійність, безпека та спостережуваність SpendWise

> Версія документа: 1.0  
> Система: SpendWise / Finance-analysis  
> Технологічна база: Java 17, Spring Boot 3.5, React 19 + TypeScript, H2 або PostgreSQL 16, Flyway, Docker Compose.  
> Статус тверджень: **Реалізовано** — підтверджено кодом/конфігурацією; **Проєктне рішення** — рекомендація або ціль, яку потрібно впровадити/перевірити.

## 0. Межі та фактична архітектура

SpendWise — модульний клієнт-серверний вебзастосунок. Frontend — SPA на React/TypeScript; backend — один Spring Boot застосунок із модулями автентифікації, профілю, витрат, категорій, бюджетів, груп, розрахунків, аналітики, ML-класифікації, пошти та адміністрування. Дані зберігаються у реляційній БД через JPA/Hibernate, схема керується Flyway.

**Факти з репозиторію:**
- Backend: Java 17 / Spring Boot 3.5.16, Spring MVC, Spring Security, Spring Data JPA, Bean Validation, Actuator, Spring Mail.
- Frontend: React 19, TypeScript, Vite, TanStack Query, Recharts.
- БД за замовчуванням — H2 у файловому режимі; профіль `postgres` підключає PostgreSQL. `hibernate.ddl-auto=validate`, міграції — Flyway.
- Docker Compose описує `db` (PostgreSQL 16), `app` і `backup` (щоденний `pg_dump`, зберігаються 7 останніх архівів).
- ML-класифікатор реалізований у Java всередині backend: TF-IDF + softmax/logistic regression. Це **не окремий зовнішній ML-сервіс**.
- Фонові ML-завдання зберігаються у `classification_jobs`; воркери використовують блокування `FOR UPDATE SKIP LOCKED`, lease token, повторні спроби та перевірку версії витрати.
- Пошта записується в `outbox_emails`; за наявності SMTP виконується зовнішнє надсилання.
- Існують idempotency keys, optimistic versioning, pessimistic locking для групових операцій, аудит груп, резервне копіювання.
- TLS завершується на reverse proxy під час розгортання; у compose-файлі HTTPS proxy не описаний.

**Важливо:** старі файли `docs/architecture_and_sequence_diagram/*` містили Python/FastAPI. Вони не відповідають поточній реалізації й мають бути замінені діаграмами з цього документа.

## 1. ER-модель і сутності

### 1.1. ER-діаграма

```mermaid
erDiagram
    USERS ||--o{ EXPENSES : owns
    USERS ||--o{ EMAIL_TOKENS : verifies
    USERS ||--o{ REFRESH_TOKENS : refreshes
    USERS ||--o{ CATEGORY_BUDGETS : configures
    USERS ||--o{ GROUP_MEMBERS : joins
    USERS ||--o{ GROUP_INVITATIONS : invites
    USERS ||--o{ EXPENSE_GROUPS : creates
    USERS ||--o{ EXPENSE_SHARES : receives
    USERS ||--o{ SETTLEMENTS : participates
    USERS ||--o{ ML_FEEDBACK : submits
    CATEGORIES ||--o{ EXPENSES : classifies
    CATEGORIES ||--o{ CATEGORY_BUDGETS : limits
    CATEGORIES ||--o{ ML_PREDICTIONS : suggested
    EXPENSE_GROUPS ||--o{ GROUP_MEMBERS : contains
    EXPENSE_GROUPS ||--o{ GROUP_INVITATIONS : invites
    EXPENSE_GROUPS ||--o{ EXPENSES : groups
    EXPENSE_GROUPS ||--o{ SETTLEMENTS : settles
    EXPENSE_GROUPS ||--o{ GROUP_AUDIT_LOG : audits
    EXPENSES ||--o{ EXPENSE_SHARES : splits
    EXPENSES ||--o| ML_PREDICTIONS : predicts
    EXPENSES ||--o{ CLASSIFICATION_JOBS : queues
    USERS ||--o{ CLASSIFICATION_JOBS : requests
    USERS ||--o{ IDEMPOTENCY_KEYS : owns
    USERS {
      uuid id PK
      varchar email UK
      varchar password_hash
      varchar display_name
      varchar preferred_currency
      varchar role
      varchar status
      boolean email_verified
      boolean ml_consent
      numeric monthly_budget
      timestamptz created_at
      timestamptz updated_at
      bigint version
    }
    CATEGORIES {
      uuid id PK
      uuid owner_id FK
      varchar name
      varchar name_normalized
      varchar color
      varchar icon
      varchar system_key UK
      timestamptz created_at
      bigint version
    }
    EXPENSES {
      uuid id PK
      uuid owner_id FK
      uuid payer_id FK
      uuid group_id FK
      numeric amount
      varchar currency
      varchar description
      date expense_date
      uuid category_id FK
      varchar split_type
      timestamptz created_at
      timestamptz updated_at
      bigint version
    }
    EXPENSE_GROUPS {
      uuid id PK
      varchar name
      varchar description
      varchar kind
      varchar base_currency
      varchar status
      uuid created_by FK
      timestamptz created_at
      timestamptz closed_at
      uuid closed_by FK
      bigint version
    }
    GROUP_MEMBERS {
      uuid id PK
      uuid group_id FK
      uuid user_id FK
      varchar role
      varchar status
      timestamptz joined_at
    }
    EXPENSE_SHARES {
      uuid id PK
      uuid expense_id FK
      uuid user_id FK
      numeric amount
      numeric percent
      int weight
    }
    SETTLEMENTS {
      uuid id PK
      uuid group_id FK
      uuid debtor_id FK
      uuid creditor_id FK
      numeric amount
      varchar currency
      varchar status
      varchar note
      uuid created_by FK
      timestamptz created_at
      timestamptz resolved_at
      uuid resolved_by FK
      bigint version
    }
    CLASSIFICATION_JOBS {
      uuid id PK
      uuid expense_id FK
      uuid owner_id FK
      bigint source_version
      varchar model_version
      varchar status
      int attempts
      timestamptz available_at
      timestamptz lease_until
      uuid lease_token
      uuid result_category_id FK
      double result_confidence
      boolean applied
    }
    ML_PREDICTIONS {
      uuid id PK
      uuid expense_id FK
      uuid suggested_category_id FK
      double confidence
      varchar model_version
      bigint source_version
      boolean accepted
      timestamptz created_at
    }
    GROUP_AUDIT_LOG {
      uuid id PK
      uuid group_id FK
      uuid actor_id FK
      varchar action
      varchar entity_type
      uuid entity_id
      varchar summary
      text details
      varchar dedup_key UK
      timestamptz created_at
    }
```

Діаграма показує основні зв'язки. Додаткові таблиці `email_tokens`, `refresh_tokens`, `outbox_emails`, `category_budgets`, `group_invitations`, `idempotency_keys`, `ml_feedback` також є частиною фізичної схеми V1.

### 1.2. Опис ключових сутностей (17 таблиць)

| Сутність / таблиця | Призначення та основні дані | Ключові зв'язки / обмеження |
|---|---|---|
| `users` | Обліковий запис, email, password hash, ім'я, валюта, роль, статус, згода ML, бюджет | PK `id`; унікальний email; `version` для optimistic locking |
| `email_tokens` | Токени підтвердження email та інших email-операцій; зберігається hash, строк дії, дата використання | FK `user_id` з CASCADE; унікальний `token_hash` |
| `refresh_tokens` | Ротація refresh-токенів, сімейство токенів, відкликання та заміна | FK `user_id`; унікальний hash; індекс `family_id` |
| `outbox_emails` | Черга/історія повідомлень: адресат, тема, тіло, посилання, delivered | Запис у БД; SMTP опційний |
| `categories` | Системні та користувацькі категорії, колір, іконка, нормалізована назва | FK owner; unique `(owner_id,name_normalized)` і `system_key` |
| `category_budgets` | Ліміт користувача для категорії | FK user/category; unique `(user_id,category_id)` |
| `expense_groups` | Спільна група/подія, базова валюта, стан ACTIVE/CLOSED, власник | FK creator/closer; `version` |
| `group_members` | Участь користувача в групі, роль та статус | FK group/user; unique `(group_id,user_id)` |
| `group_invitations` | Запрошення в групу за email, hash токена, статус, строк дії | FK group/inviter; unique token hash |
| `expenses` | Особиста або групова витрата: сума, валюта, опис, дата, платник, категорія, група | FK owner/payer/group/category; amount > 0; `version` |
| `expense_shares` | Частка витрати, що припадає на учасника: сума, відсоток або вага | FK expense/user; unique `(expense_id,user_id)` |
| `settlements` | Погашення боргу між учасниками, сума, статус, підтвердження | FK group/debtor/creditor/creator/resolver; amount > 0; `version` |
| `group_audit_log` | Історія змін групи, actor, дія, entity, summary, details, dedup key | FK group; unique `dedup_key` |
| `ml_predictions` | Результат класифікації: запропонована категорія, confidence, версія моделі/джерела, прийняття | FK expense/category; unique expense |
| `classification_jobs` | Durable черга ML-завдань, стан, спроби, lease, результат | FK expense/user/category; unique `(expense_id,source_version,model_version)` |
| `idempotency_keys` | Дедуплікація повторних команд: user, operation, key, hash запиту, закешована відповідь, expiry | FK user; unique `(user_id,operation,idem_key)` |
| `ml_feedback` | Добровільний feedback користувача для навчання: опис і правильна категорія | FK user/category |

## 2. Data retention policy

Політика нижче є **проєктною рекомендацією**, а не доказом автоматичного видалення всіх записів. У поточній схемі є строки дії токенів і механізм зберігання 7 резервних копій, але повноцінні retention jobs для кожної таблиці не підтверджені.

| Клас даних | Приклади | Класифікація | Рекомендований строк зберігання | Видалення / архівація |
|---|---|---|---|---|
| Облікові дані | email, password_hash, display_name, role | Конфіденційні, персональні | До закриття акаунта + до 30 днів на завершення видалення/резервних циклів | Видалення акаунта; password hash ніколи не логувати |
| Фінансові записи | expenses, expense_shares, settlements, budgets | Висококонфіденційні | Поки акаунт активний; після видалення — негайне логічне видалення та фізичне очищення з backup за циклом | CASCADE/анонімізація лише після перевірки залежностей та правових вимог |
| Групові дані | groups, members, invitations, audit | Конфіденційні | Активна група + 3 роки як рекомендований аудитний горизонт | Закриті групи архівувати; токени запрошень очищати після expiry |
| Токени безпеки | email_tokens, refresh_tokens | Секрети/високоризикові | До expiry/revocation + до 30 днів для виявлення зловживань | Видаляти прострочені/відкликані; зберігати лише hash |
| ML дані | ml_predictions, classification_jobs, ml_feedback | Конфіденційні, похідні персональні | Jobs: 30 днів після завершення; predictions: поки пов'язана витрата; feedback — до відкликання згоди або видалення акаунта | Чистити завершені jobs; поважати `ml_consent` |
| Email outbox | адреса, тема, тіло, action_url | Конфіденційні, персональні | 90 днів | Очищення доставлених/прострочених листів; токени в URL не зберігати у відкритому вигляді |
| Idempotency | ключ, hash запиту, response body | Внутрішні/можуть містити фінансові дані | 24–72 години після завершення операції | Автоматичне очищення за `expires_at` |
| Технічні журнали | trace id, latency, status, помилки | Внутрішні; без payload | 30 днів online, 90 днів архів | Ротація; не логувати паролі, токени, повні фінансові payload |
| Резервні копії | дампи БД | Висококонфіденційні | 7 останніх щоденних копій (поточний compose) | Шифрувати, обмежити доступ, тестувати restore, безпечно видаляти старі |
| Агрегована телеметрія | кількість витрат, funnel counts | Низький ризик після агрегації | 13 місяців | Зберігати агрегати без user_id/email |

**Обов'язкові правила:**
1. Зберігати тільки необхідні дані (data minimization).
2. Передавати дані через TLS у production; шифрувати backup і диски.
3. Токени зберігати тільки у вигляді hash; секрети — у secret manager/environment, не в Git.
4. Логи та метрики не повинні містити email, назви витрат, суми конкретної людини, JWT або refresh token.
5. Видалення акаунта має враховувати FK, групові борги, аудит, legal hold і backup lifecycle.
6. Згода `ml_consent` має бути перевірена перед використанням `ml_feedback` для навчання.

## 3. Consensus, batching, streaming, consistency

### 3.1. Consensus

**Поточний стан:** система — один модульний backend + одна реляційна БД. У проєкті немає Raft/Paxos, Kafka або розподіленого кластера, тому окремий distributed consensus не потрібний і не реалізований.

**Рішення:** PostgreSQL є єдиним авторитетним джерелом істини. Узгодженість між конкурентними запитами забезпечують транзакції БД, constraints, row locks та optimistic versioning. Для кількох реплік backend це залишається коректним, якщо всі вони використовують одну primary DB.

### 3.2. Batching

- ML workers обробляють чергу циклом: до 20 завдань за одну ітерацію `drain`; кількість воркерів конфігурується (`workers`, типово 2), poll interval — 500 ms.
- Запити до БД мають використовувати pagination/limit; не завантажувати весь ledger у пам'ять.
- Для експорту CSV доцільний streaming response або пакетне читання сторінками.
- Масові видалення expired tokens/jobs/idempotency keys потрібно виконувати невеликими batch-ами, щоб не блокувати транзакції.
- Не слід додавати batching фінансових команд, якщо це змінює семантику атомарності окремих операцій.

### 3.3. Streaming

**Поточний стан:** HTTP API — request/response; ML — асинхронна durable queue у БД, але це не event streaming платформа. Немає підтвердження використання Kafka/RabbitMQ/SSE/WebSocket.

**Рішення:** для великих CSV export/import — потокове читання/запис; для UI прогресу ML — polling endpoint за `classification_jobs` (поточна модель даних це підтримує). Якщо з'явиться вимога real-time оновлень для багатьох клієнтів, розглянути SSE. Повноцінний брокер подій вводити лише за потреби масштабування.

### 3.4. Consistency

| Сценарій | Механізм | Очікувана гарантія |
|---|---|---|
| Створення/оновлення витрати | `@Transactional`, FK/check constraints | Атомарне збереження |
| Повторний POST | `idempotency_keys` + request hash | Одна логічна операція на ключ |
| Конкурентне редагування | `version` / expectedVersion | Відхилення застарілого запису (409) |
| Додавання витрати у групу | lock групи + транзакція | Послідовне оновлення групового ledger |
| Підтвердження settlement | pessimistic lock, перевірка статусу | Перехід PENDING → CONFIRMED не більше одного разу |
| ML queue | `SKIP LOCKED`, lease token, source_version | Один активний власник job; застарілий результат не застосовується |
| Email | outbox row у транзакції | Запис наміру відправлення з бізнес-операцією; доставка SMTP може бути eventual |
| Аналітика | SQL/JPA read queries | Читання committed стану; кешування не припускати без окремої реалізації |

## 4. Модель інтеракцій (CID) та RMA workbook

CID у цьому документі трактується як component/interaction diagram: показує учасників і межі взаємодії. Для перевірки відмов додаються sequence diagrams. П'ять сценаріїв охоплюють ключові бізнес-флови.

### 4.1. Загальна CID / component interaction

```mermaid
flowchart LR
    U[Користувач] --> FE[React SPA]
    FE -->|HTTPS REST| API[Spring Boot API]
    API --> SEC[Spring Security / JWT]
    API --> AUTH[Auth module]
    API --> EXP[Expense / Category]
    API --> GROUP[Groups / Settlements]
    API --> ANA[Analytics / Export]
    API --> MLQ[Classification Job Service]
    MLQ --> WORKER[ML Workers]
    WORKER --> MODEL[TF-IDF + Softmax model]
    AUTH --> DB[(H2 / PostgreSQL)]
    EXP --> DB
    GROUP --> DB
    ANA --> DB
    MLQ --> DB
    API --> MAIL[MailService / Outbox]
    MAIL --> DB
    MAIL -. SMTP optional .-> SMTP[SMTP provider]
    API --> OBS[Logs / Actuator]
```

### 4.2. П'ять interaction scenarios

#### I1. Реєстрація та підтвердження email

```mermaid
sequenceDiagram
    actor User
    participant FE as React SPA
    participant API as AuthController
    participant Auth as AuthService
    participant DB as PostgreSQL/H2
    participant Mail as MailService/Outbox
    User->>FE: Заповнює реєстрацію
    FE->>API: POST /auth/register
    API->>Auth: validate + register
    Auth->>DB: INSERT users + email_tokens
    Auth->>Mail: send verification message
    Mail->>DB: INSERT outbox_emails
    DB-->>Auth: commit
    Auth-->>FE: 201 / registration result
    User->>FE: Відкриває verification link
    FE->>API: POST/GET verification token
    API->>Auth: verify token
    Auth->>DB: mark token used, email_verified=true
    API-->>FE: success
```

#### I2. Створення витрати та idempotency

```mermaid
sequenceDiagram
    actor User
    participant FE as React SPA
    participant API as ExpenseController
    participant S as ExpenseService
    participant IDEM as IdempotencyService
    participant DB as PostgreSQL/H2
    User->>FE: Вводить суму, дату, опис
    FE->>API: POST /expenses + Idempotency-Key
    API->>S: createExpense
    S->>IDEM: begin(user, operation, key, requestHash)
    IDEM->>DB: find/insert idempotency record
    S->>DB: validate category + INSERT expense
    S->>DB: persist response snapshot/status
    DB-->>S: commit
    S-->>API: Expense DTO
    API-->>FE: 201 Created
    Note over FE,DB: Повтор із тим самим key і hash повертає збережений результат
```

#### I3. ML classification queue

```mermaid
sequenceDiagram
    actor User
    participant FE as React SPA
    participant API as ExpenseController
    participant S as ExpenseService
    participant Q as ClassificationJobService
    participant DB as PostgreSQL/H2
    participant W as ClassificationWorker
    participant M as ExpenseClassifier

    User->>FE: Створює витрату без категорії
    FE->>API: POST /expenses
    API->>S: create
    S->>DB: INSERT expense
    S->>Q: enqueue(expense, sourceVersion, modelVersion)
    Q->>DB: INSERT classification_jobs
    API-->>FE: expense + job reference/status

    loop Poll interval
        W->>Q: claim()
        Q->>DB: SELECT ... FOR UPDATE SKIP LOCKED
        DB-->>Q: job + lease token
        Q-->>W: claimed job
        W->>M: predict(description)
        M-->>W: category + confidence
        W->>Q: complete(lease, sourceVersion, result)
        Q->>DB: Verify lease and version
        Q->>DB: Persist prediction
    end

    FE->>API: GET job/status or refresh expense
    API-->>FE: Classification status/result
```

#### I4. Створення групової витрати та розподіл часток

```mermaid
sequenceDiagram
    actor User
    participant FE as React SPA
    participant API as GroupController
    participant S as GroupExpenseService
    participant Access as GroupAccess
    participant Calc as SplitCalculator
    participant DB as PostgreSQL/H2
    participant Audit as AuditService
    User->>FE: Вказує платника, суму, split rules
    FE->>API: POST /groups/{id}/expenses
    API->>S: create
    S->>DB: lock group row
    S->>Access: requireMember + requireActive
    Access->>DB: check membership/status
    S->>Calc: computeShares
    Calc-->>S: shares
    S->>DB: INSERT expense + expense_shares
    S->>Audit: log EXPENSE_CREATED
    Audit->>DB: INSERT group_audit_log
    DB-->>S: commit
    S-->>FE: GroupExpense DTO
```

#### I5. Підтвердження погашення боргу

```mermaid
sequenceDiagram
    actor Creditor as Одержувач
    participant FE as React SPA
    participant API as GroupController
    participant S as SettlementService
    participant DB as PostgreSQL/H2
    participant Audit as AuditService
    Creditor->>FE: Підтверджує отримання коштів
    FE->>API: POST confirm settlement
    API->>S: confirm(userId, groupId, settlementId)
    S->>DB: lock group then settlement
    S->>S: check member + creditor + PENDING
    alt status is PENDING
      S->>DB: UPDATE status=CONFIRMED, resolved_at/by
      S->>Audit: log settlement confirmation
      Audit->>DB: INSERT group_audit_log
      DB-->>S: commit
      S-->>FE: confirmed
    else already resolved / invalid actor
      S-->>FE: 409 conflict or 403 forbidden
    end
```

### 4.3. RMA workbook — 5 × 3 = 15 сценаріїв відмов

RMA = Reliability/Resilience/Recovery analysis. Кожна інтеракція має мінімум три відмови з причиною, впливом, виявленням і відновленням.

| ID | Інтеракція | Помилка / причина | Вплив | Detection | Recovery / mitigation |
|---|---|---|---|---|---|
| I1-F1 | Реєстрація | БД недоступна під час INSERT | Реєстрація не завершується | DB connection errors, 5xx rate | Повернути контрольовану помилку; retry лише для безпечної транзакції |
| I1-F2 | Реєстрація | Email вже існує / race condition | Дублікат акаунта | unique constraint violation | Перетворити на 409 `EMAIL_ALREADY_REGISTERED`; не повторювати без зміни email |
| I1-F3 | Підтвердження | Токен прострочений, використаний або hash не знайдено | Акаунт не активується | invalid/expired token counter | Відхилити токен; дати повторно надіслати лист; не розкривати існування email |
| I2-F1 | Створення витрати | Timeout після commit, клієнт не отримав відповідь | Користувач може повторити POST | повторний idempotency key | Повернути збережений response за тим самим key/hash |
| I2-F2 | Створення витрати | Той самий key, але інший request hash | Неоднозначна команда | hash mismatch | 409 idempotency conflict; вимагати новий key |
| I2-F3 | Створення витрати | FK/validation/DB constraint error | Запис не збережено | SQL constraint + API error logs | Rollback усієї транзакції; показати field-level validation |
| I3-F1 | ML queue | Worker завершується після claim | Job зависає RUNNING | `lease_until` прострочений | Повторно claim прострочений lease; обмежити attempts |
| I3-F2 | ML queue | Помилка класифікатора/невалідний опис | Категорія не запропонована | failed jobs, `last_error` | Retry з backoff до max attempts; ручний вибір категорії |
| I3-F3 | ML queue | Витрату оновлено після enqueue | Застаріла категорія може перезаписати нові дані | `source_version` != expense.version | Не застосовувати результат; завершити job як stale/superseded |
| I4-F1 | Групова витрата | Користувач не є активним учасником | Несанкціонована зміна | 403/404, denied access counter | Відхилити команду; перевіряти membership на backend |
| I4-F2 | Групова витрата | Паралельне редагування / lock timeout | Конфлікт або затримка | lock wait, 409 rate | Повернути 409/503; оновити стан і повторити вручну |
| I4-F3 | Розподіл часток | Суми часток не дорівнюють загальній сумі через округлення/невалідні ваги | Фінансовий дисбаланс | invariant check / unit tests | SplitCalculator розподіляє залишок копійок детерміновано; транзакційний rollback |
| I5-F1 | Settlement | Підтверджує не creditor | Несанкціонована зміна боргу | 403 `SETTLEMENT_PARTY_REQUIRED` | Відхилити; аудитувати спробу без чутливих payload |
| I5-F2 | Settlement | Повторне підтвердження / гонка двох запитів | Подвійний перехід статусу | status/version conflict | Lock group+settlement; ідемпотентна обробка вже CONFIRMED |
| I5-F3 | Settlement | DB connection loss під час commit | Невідомий клієнту результат | transaction error + trace id | Перечитати стан settlement; повторити без дублювання; транзакція визначає атомарний результат |

## 5. Threat model основних фловів

Метод: STRIDE. Рівень ризику: Critical / High / Medium. Загрози наведені для реальних активів: фінансові записи, акаунти, refresh tokens, запрошення, групові баланси, ML feedback.

### 5.1. Flow A — автентифікація та керування сесією

```mermaid
flowchart TD
    U[Browser / User] --> TLS[TLS reverse proxy]
    TLS --> API[Spring Security filter chain]
    API --> JWT[JWT access token validation]
    API --> AUTH[AuthService]
    AUTH --> DB[(users / refresh_tokens / email_tokens)]
    AUTH --> OUTBOX[outbox_emails]
    OUTBOX -. optional .-> SMTP[SMTP]
    U -->|verification/reset link| API
```

| STRIDE | Загроза | Приклад | Ризик |
|---|---|---|---|
| S | Підміна користувача | Викрадений access/refresh token | Critical |
| T | Підміна запиту | Повторне використання старого refresh token | High |
| R | Відмова від дії | Користувач заперечує зміну пароля без аудиту | Medium |
| I | Розкриття інформації | Витік email/token через логи або mailbox | High |
| D | Відмова в обслуговуванні | Credential stuffing / auth flood | High |
| E | Підвищення привілеїв | Зміна ролі через mass assignment або незахищений admin endpoint | Critical |

### 5.2. Flow B — фінансова та групова операція

```mermaid
flowchart TD
    U[Authenticated user] --> FE[React SPA]
    FE --> API[Expense / Group API]
    API --> AUTHZ[Ownership + group membership checks]
    AUTHZ --> SVC[Transactional service]
    SVC --> DB[(expenses / shares / settlements)]
    SVC --> AUDIT[group_audit_log]
    SVC --> Q[classification_jobs]
    Q --> W[ML worker]
    W --> P[ml_predictions]
```

| STRIDE | Загроза | Приклад | Ризик |
|---|---|---|---|
| S | Підміна учасника | Підміна payerId/debtorId у запиті | High |
| T | Підміна даних | Зміна суми/частки/валюти в transit або через API | Critical |
| R | Відмова від дії | Заперечення підтвердження погашення без аудиту | High |
| I | Розкриття | IDOR: читання чужої витрати або групи | Critical |
| D | Виснаження ресурсів | Масові дорогі analytics/export/ML запити | High |
| E | Підвищення привілеїв | Звичайний member викликає admin operation | Critical |

### 5.3. Mitigation plan — 12 найкритичніших загроз

| № | Загроза | Пріоритет | Контрзахід | Перевірка / критерій готовності |
|---|---|---|---|---|
| 1 | Викрадення refresh token | Critical | HttpOnly + Secure + SameSite cookie; rotation; hash у БД; reuse detection; короткий access TTL | Інтеграційний тест rotation/reuse; cookie flags перевірені |
| 2 | IDOR до чужих витрат/груп | Critical | Перевірка owner/member на кожному endpoint у service layer; 404 для ресурсів, які не можна розкривати | Негативні API-тести user A → resource user B |
| 3 | Підвищення ролі до ADMIN | Critical | Роль тільки з trusted server-side state; DTO allowlist; окремий admin authorization rule | Тести на role tampering та endpoint matrix |
| 4 | Зміна фінансової суми/частки | Critical | Bean Validation + Money/BigDecimal + DB CHECK; транзакції; audit | Boundary tests, invariant tests, rollback tests |
| 5 | Replay/double-submit витрати | High | Idempotency key + request hash + expiry | Два однакові POST створюють один expense |
| 6 | CSRF / викрадення cookie | High | SameSite policy, CSRF protection для cookie-auth endpoints, Origin/Referer validation | Security tests з cross-site POST |
| 7 | Brute force / credential stuffing | High | Rate limit, progressive delay, generic auth errors, мониторинг login failures | Перевірити 429 та alert за піком failed logins |
| 8 | Витік секретів/PII у логах | High | Redaction для Authorization, cookies, email tokens, descriptions; structured logs | Автоматичний test/log scan не знаходить секретів |
| 9 | Витік backup | Critical | Encryption at rest, доступ за least privilege, окреме зберігання ключів, restore drill | Перевірка доступів та відновлення з зашифрованої копії |
| 10 | Підміна/повторне застосування ML result | High | Lease token + source_version + model_version; consent gate; не застосовувати stale job | Тест: змінити expense до завершення job |
| 11 | Зловживання invitation token | High | Зберігати лише hash; короткий TTL; одноразове використання; зв'язок з email/group | Тести expired/reused/wrong-email token |
| 12 | DoS дорогими операціями | High | Rate limits; pagination; query timeouts; bounded worker pool; export limits | Load test + alert latency/DB pool/queue age |

Додатково: production має працювати тільки через HTTPS; CORS — allowlist конкретних origin; секрети — поза репозиторієм; залежності — регулярно оновлювати; адміністративні дії — аудіювати.

## 6. Інфраструктурна діаграма та типи ресурсів

```mermaid
flowchart TB
    subgraph Internet
      Browser[User browser]
    end
    subgraph Edge["Edge / DMZ (production deployment)"]
      DNS[DNS]
      TLS[Reverse proxy / TLS termination]
    end
    subgraph AppTier["Application tier"]
      SPA[React SPA static assets]
      API[Spring Boot application]
      ML[Embedded ML worker pool]
      ACT[Spring Actuator health/info]
    end
    subgraph DataTier["Data tier — private network"]
      DB[(PostgreSQL 16 primary)]
      VOL[(Persistent DB volume)]
      BACKUP[Backup container: pg_dump]
      STORE[(Backup storage)]
    end
    subgraph External
      SMTP[SMTP provider - optional]
    end
    Browser --> DNS --> TLS
    TLS --> SPA
    TLS --> API
    API --> ML
    API --> DB
    ML --> DB
    DB --> VOL
    BACKUP --> DB
    BACKUP --> STORE
    API -. optional mail .-> SMTP
    API --> ACT
```

### 6.1. Ресурси та їх призначення

| Ресурс | Тип | Поточний / цільовий стан | Дані / залежності | Масштабування |
|---|---|---|---|---|
| Browser | Client | Реалізовано | UI, access token/session state | Кількість користувачів |
| React SPA | Static frontend | Збирається Vite/Maven; роздача застосунком | JS/CSS assets, API base URL | CDN або кілька web nodes |
| Reverse proxy | Edge network | Цільове production розміщення, не в compose | TLS cert, forwarded headers | Горизонтально / managed LB |
| Spring Boot app | Compute/container | Docker service `app` | REST, auth, business modules | Stateless replicas за спільної DB |
| ML worker pool | Background compute | Вбудований пул потоків, типово 2 | `classification_jobs`, model artifacts | Збільшення workers із контролем DB |
| PostgreSQL | Relational database | Compose `db`, PostgreSQL 16 | Усі транзакційні дані | Вертикально; read replicas лише для read-heavy навантаження |
| H2 | Embedded DB | Локальний default profile | Локальний файл `./data` | Для production краще PostgreSQL |
| Persistent volume | Storage | `pgdata`, `appdata` | DB і application data | Диск/volume capacity |
| Backup service | Batch container | Compose `backup`, щоденний pg_dump | `.dump` архіви, 7 останніх | Окреме off-site копіювання |
| SMTP | External service | Опційно через env | Email delivery | Провайдерська квота |
| Actuator | Monitoring endpoint | `/actuator/health`, `/actuator/info` | Health status | Scrape від моніторингу |

**Security zones:** Internet → Edge/DMZ → App tier → Private Data tier. DB не повинна мати public ingress; дозволити доступ лише від backend і backup service. Backup storage — окрема зона з обмеженим доступом.

## 7. Функціональні метрики (product metrics)

Функціональні метрики описують, чи користувачі досягають бізнес-цілей. Їх потрібно збирати як агрегати, не включаючи email, description або конкретні суми у labels.

| Метрика | Формула / вимір | Dimensions | Зв'язок з вимогами | Джерело / подія |
|---|---|---|---|---|
| Registration completion rate | verified registrations / registration starts | day, platform | FR-01 | auth events |
| Login success rate | successful logins / login attempts | day, client | FR-02 | auth events |
| Expense creation success rate | successful creates / create attempts | day, personal/group | FR-04 | expense API |
| Expense edit success rate | successful updates / update attempts | day, conflict/no conflict | FR-05 | expense API |
| Expense deletion rate | deleted expenses / delete attempts | day, personal/group | FR-05 | expense API |
| Categorization coverage | expenses with category / all expenses | day, system/custom | FR-06/07 | expense + category |
| ML suggestion acceptance rate | accepted predictions / shown predictions | model_version, category | FR-06 | ml_predictions.accepted |
| ML auto-apply rate | auto-applied predictions / completed jobs | model_version | FR-06 | classification_jobs.applied |
| Budget threshold hit rate | users crossing 80% / users with budget | month, budget type | FR-09 | budget calculations |
| Group invitation acceptance | accepted invitations / valid invitations | day, invite channel | FR-11 | group_invitations.status |
| Group expense split completion | valid splits / group expense creates | split_type, group size band | FR-12/13 | expenses + shares |
| Settlement confirmation rate | confirmed settlements / created settlements | day, partial/full | FR-16 | settlements.status |
| CSV export success rate | successful exports / export requests | day, personal/group | FR-19 | export controller |
| Group closure completion | closed groups with no new expenses / close attempts | month | FR-21 | group status |
| Audit coverage | audited mutations / eligible group mutations | action type | FR-22 | group_audit_log |

### 7.1. Funnels

**Funnel A — активація користувача**

1. `registration_started`
2. `registration_succeeded`
3. `email_verified`
4. `first_login`
5. `first_expense_created`

Ключові показники: conversion між кроками, median time to first expense, drop-off на verification. Вимоги: FR-01, FR-02, FR-04.

**Funnel B — групова витрата до погашення**

1. `group_created`
2. `invitation_sent`
3. `invitation_accepted`
4. `group_expense_created`
5. `shares_computed`
6. `settlement_created`
7. `settlement_confirmed`

Ключові показники: invitation acceptance, group expense completion, частка погашених settlement, median time to confirmation. Вимоги: FR-10…FR-16.

**Правило збору:** funnel events мають мати pseudonymous user/group identifier у захищеному analytics store; не передавати email, назву групи, опис витрати або точні суми. Події мають дедуплікуватися за event id.

## 8. Monitoring — операційні метрики

Наведені метрики — рекомендований набір для production. Actuator health/info уже присутній, але повноцінний Prometheus/Grafana stack у compose не підтверджений.

| Метрика | Тип / одиниця | Dimensions | Інфраструктурний зв'язок | Як збирати |
|---|---|---|---|---|
| HTTP request rate | requests/sec | route template, method, status | Spring Boot API | Micrometer HTTP server metrics |
| HTTP error rate | % 5xx/4xx | route, status family | API / proxy | Micrometer + access logs |
| API latency p50/p95/p99 | ms | route, method | API CPU, DB wait | Micrometer histogram |
| JVM heap usage | bytes / % | pool | App container memory | Micrometer JVM |
| JVM GC pause | ms | collector | App CPU/latency | Micrometer JVM |
| CPU utilization | % | container/service | app, DB, backup | cAdvisor / host metrics |
| Container memory | bytes / % | container | app/db/backup | Docker stats / cAdvisor |
| DB connections active/idle | connections | pool | HikariCP/PostgreSQL | Hikari + PG exporter |
| DB query latency | ms | query class | PostgreSQL storage/CPU | datasource instrumentation / pg_stat_statements |
| DB disk usage | bytes / % | database/volume | pgdata volume | node exporter / PG exporter |
| ML queue depth | jobs | status | classification_jobs | custom Micrometer gauge |
| ML queue oldest age | seconds | status/model | worker pool + DB | SQL gauge |
| ML job failure/retry rate | jobs/min, % | status, model_version | ML worker | custom counters |
| Backup age / duration / size | seconds/bytes | backup status | backup container/storage | backup job logs + custom gauge |
| SMTP delivery failure rate | % | provider/result | SMTP dependency | MailService counters/logs |

### 8.1. Збір та передача метрик

1. Spring Boot Actuator/Micrometer експортує JVM, HTTP, HikariCP і custom business-operational metrics.
2. Prometheus (цільова інфраструктура) scrape-ить `/actuator/prometheus`; endpoint потрібно додати до exposure і захистити мережею/авторизацією.
3. PostgreSQL exporter збирає connections, locks, transaction rate, cache hit, deadlocks, replication (якщо є).
4. cAdvisor/node exporter збирають CPU, memory, filesystem, container restart.
5. Логи — structured JSON з `traceId`, route template, status, duration; без токенів/PII.
6. Grafana показує dashboards: API, DB, ML queue, backup, security.
7. Alertmanager надсилає повідомлення у погоджений канал. Самі Prometheus/Grafana/Alertmanager не входять до поточного docker-compose і є планом observability.

## 9. Alerting — пороги, критичність та mitigation

Пороги — стартові SLO/операційні значення для тестового production профілю; їх потрібно уточнити після load test і базового періоду спостереження.

| Метрика | Warning | Critical | Тип / критичність | Mitigation plan |
|---|---|---|---|---|
| HTTP 5xx rate | > 1% за 5 хв | > 5% за 5 хв | Rate; High/Critical | Перевірити traceId та останній deploy; rollback; перевірити DB/SMTP |
| API p95 latency | > 800 ms за 10 хв | > 2 s за 5 хв | Latency; Medium/High | Визначити повільні route/query; обмежити expensive requests; scale app/DB |
| API availability | < 99.5% за 15 хв | < 99% за 5 хв | Availability; High/Critical | Health check; restart unhealthy instance; перевірити proxy/DB |
| DB connections | > 80% pool 5 хв | > 95% pool 2 хв | Saturation; High | Знайти довгі транзакції; перевірити leak; не збільшувати pool без DB capacity |
| DB disk usage | > 75% | > 90% | Capacity; High/Critical | Розширити volume; перевірити WAL/backup retention; очистити безпечні тимчасові дані |
| ML queue oldest age | > 2 хв | > 10 хв | Queue lag; Medium/High | Перевірити workers, failed jobs, DB locks; збільшити workers обережно |
| ML job failure rate | > 5% за 15 хв | > 20% за 10 хв | Error rate; Medium/High | Перевірити model/version/data; pause auto-apply; retry або fallback на ручну категорію |
| Backup age | > 26 год | > 48 год або latest backup unverified | Freshness/integrity; High/Critical | Запустити backup вручну; перевірити storage/DB credentials; виконати restore test |
| JVM heap | > 80% 10 хв | > 95% 3 хв / OOM | Saturation; High | Heap dump за безпечним процесом; знайти memory leak; збільшити memory limit |
| Auth failures | > 20 невдалих логінів/IP за 5 хв | > 100 за 5 хв або аномальний розподілений сплеск | Security; High/Critical | Rate-limit/block source; перевірити account takeover; примусово revoke refresh family за потреби |

**Alert hygiene:** додати `for` duration, дедуплікацію, runbook URL, власника alert; не включати email/user id у labels. Під час інциденту заборонено вимикати аудит/безпеку як «швидке виправлення».

## 10. Пріоритетний план впровадження

| Пріоритет | Робота | Причина | Definition of Done |
|---|---|---|---|
| P0 | Перевірити auth cookie flags, CSRF, JWT secret management | Захист сесій | Security integration tests пройшли |
| P0 | Перевірити ownership/member authorization для всіх endpoints | Захист фінансових даних | IDOR test matrix пройшла |
| P0 | Шифрування та ізоляція backup storage | Високий ризик витоку | Restore drill з encrypted backup |
| P1 | Додати Prometheus registry та `/actuator/prometheus` | Метрики API/JVM/DB | Prometheus scrape успішний |
| P1 | Додати custom ML queue/backup/SMTP metrics | Видимість async та backup | Dashboard показує lag/failure/freshness |
| P1 | Реалізувати retention cleanup jobs | Обмеження строків зберігання | Dry-run + тест видалення expired records |
| P1 | Додати audit для критичних account/admin дій | Non-repudiation | Події мають actor/action/time/traceId |
| P2 | Додати structured JSON logging + redaction | Кореляція інцидентів | Перевірка логів на секрети |
| P2 | Load test для NFR-02 та HTTP SLO | Визначення реальних порогів | Звіт з throughput/p95/DB saturation |
| P2 | Переглянути retention/consent policy юридично | Персональні/фінансові дані | Затверджена policy власником продукту |


