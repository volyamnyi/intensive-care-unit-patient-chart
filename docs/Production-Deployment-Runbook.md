# Production Deployment Runbook

Supercare — пошаговий посібник із переведення застосунку в продакшн та подальшого вношення змін, які потребують зміни баз даних.

Останнє оновлення: 2026-08-20. Розглядає стан репозиторію станом на комміт, яким ви користуетесь (AGENTS.md описує стан на той момент).

Якщо ви читаєте цей документ **перший раз**, почніть з [Part 5 — FAQ](#part-5--faq-типові-питання).

---

## Зміст

- [Part 0 — Що стосується цього проєкту](#part-0--що-стосується-цього-проєкту)
- [Part 1 — Перший деплой в продакшн](#part-1--перший-деплой-в-продакшн)
- [Part 2 — Як вносити зміни, що потребують змін у БД](#part-2--як-вносити-зміни-що-потребують-змін-у-бд)
- [Part 3 — Запобігання втраті даних](#part-3--запобігання-втраті-даних)
- [Part 4 — Оперативні процедури (повсякденні)](#part-4--оперативні-процедури-повсякденні)
- [Part 5 — FAQ](#part-5--faq-типові-питання)
- [Appendix A — Шаблони змінних оточення](#appendix-a--шаблони-змінних-оточення)
- [Appendix B — systemd unit](#appendix-b--systemd-unit)
- [Appendix C — nginx reverse proxy](#appendix-c--nginx-reverse-proxy)
- [Appendix D — Щоденний backup job](#appendix-d--щоденний-backup-job)
- [Appendix E — Rollback runbook](#appendix-e--rollback-runbook)

---

## Part 0 — Що стосується цього проєкту

### 0.1 Архітектура БД, коротко

| БД | Модуль | Містить |
|---|---|---|
| `my_fullstack_core` | common | Users, RBAC matrix, audit log, system settings |
| `my_fullstack_icu` | icu-chart | Episodes, clinical days, hourly records, orders, scales, PDFs, signatures |
| `DoctorEleks` (SQL Server, схеми `llp`/`llp_transfer`) | medication-sheet | Prescription lists/items/executions, vital signs, drug-interaction catalog |
| `my_fullstack_prosth` | prosthesis-manufacturing | Prosthesis patients, orders, templates, instances, evidence |

3 фізичні бази в PostgreSQL для core/icu/prosth (CI використовує версію 16; продакшн — теж 16 або новішу) плюс SQL Server для ЛЛП (локально Docker `LLPLab`, прод — реальна МІС; [вибір DBA-пакета](../db/mssql/llp/DoctorEleks.md), для SQL Server 2022 / 110 / `Latin1_General_CI_AI` / RCSI ON — `DoctorEleks-110.sql`). Кожна PostgreSQL-база має **свій** Liquibase bean + **свій** changeset master + **свій** seed script:

| БД | Liquibase bean | Master changelog | Seed |
|---|---|---|---|
| core | `coreLiquibase` | `db/changelog/db.changelog-master-core.yaml` | `data-core.sql` |
| icu | `icuLiquibase` | `db/changelog/db.changelog-master-icu.yaml` | `data-icu.sql` |
| prosth | `prosthLiquibase` | `db/changelog/db.changelog-master-prosth.yaml` | `data-prosth.sql` |

ЛЛП не має `medLiquibase` і `data-med.sql`: PostgreSQL-конфігурації `app.datasource.med` у проєкті немає. Схема створюється **лише через Liquibase** для PostgreSQL-баз — JPA `hibernate.hbm2ddl.auto` = `none` (`MultiDatabaseSupport.java:57`); для SQL Server DDL виконує лише DBA-пакет. Ніяких ручних DDL.

### 0.2 Дві речі, які легко зробити неправильно в продакшні

**1. Сід-дані (`app.seed-data`)** — `SeedDataInitializer` виконує `data-core.sql`, `data-icu.sql`, `data-med.sql`, `data-prosth.sql` **спочатку** на кожній БД. Вони містять `ON CONFLICT (id) DO NOTHING`, тобто на вже заселеній БД не додають нових рядків і не чіпають існуючих. **Але** — вони додають `9` демо-користувачів, `50` демо-епізодів, `360` листків призначень, тощо. **У продакшні це має бути `false`**:

```
APP_SEED_DATA_ENABLED=false     # критично для продакшну
```

В `application.yml:68-69` стоїть `true` — це dev/default. За замовчуванням у `SeedDataInitializer.java:18` (`matchIfMissing = true`) теж `true`. `prod`-профіль (`application.yml:174-176`) **автоматично** ставить `app.seed-data.enabled: false`. **Не забудьте перевизначити через змінну оточення, якщо деплоїте локально.**

**Boot-guard (A2 fix):** `SeedDataGuard` — `@Component`, що виконується перед `SeedDataInitializer` (через `@DependsOn`) і **не запускає застосунок** (`IllegalStateException`), якщо активний профіль `prod` і сід-дані ввімкнено. Це практично виключає випадок «випадково ввімкнули сід у проді».

**Вартість сід-бутстрау (#429 item 7, інформаційно):** `data-med.sql` — це ~12.8 тис. `INSERT … ON CONFLICT` (~11 МБ), які виконуються на кожному dev/E2I-буті. Навіть коли всі рядки вже є, Postgres і парсить, планує та probe-ить кожне твердження — орієнтовно **15–40 с** додаткового часу старту. У production це не впливає (`APP_SEED_DATA_ENABLED=false`). Під час розвідки або при створенні скрипта міграції враховуйте цю затримку; змінювати самі файли сіду не можна (їхні байти є входами Liquibase-контрольних сум).

**Паролі більше не перезаписуються:** у `data-core.sql` обидва `INSERT ... users` використовують `ON CONFLICT (login) DO NOTHING` (а не `DO UPDATE SET password_hash = EXCLUDED.password_hash`), тож рестарт проти наявної БД **ніколи** не відкатить операторський пароль до демо-значення.

> ⚠️ **Обов'язково до go-live:** перший старт (dev, або якщо прод ввімкнув сід один раз) створює `9` демо-користувачів з публічно відомими паролями (`doctor1/doctor123`, `admin/admin123`, …). Після першого старту **замініть або вимкніть** ці облікові записи — тепер жоден рестарт ніколи не поверне паролі, але самі демо-обліковки лишаються робочими, поки ви вручну їх не закриєте.

**2. RBAC seed (`PermissionService.seedIfEmpty`)** — виконується **лише** коли `role_permissions` порожня. На першому старті в продакшні — створює `25` рядків у `permissions` і default-grants з `PermissionCatalog.defaultMatrix()`. Це **бажано** і **коректно** — ви не будете «запускати» RBAC matrix вручну. Перевірте після старту:

```sql
SELECT count(*) FROM permissions;        -- 25
SELECT role, count(*) FROM role_permissions GROUP BY role ORDER BY role;
```

Якщо число не 25 — щось пішло не так при старті. **Не** запускайте `seedIfEmpty` вручну — воно і так спрацювало (або не спрацювало, якщо БД вже не порожня).

### 0.3 `spring.sql.init` і `spring.liquibase` у application.yml

`application.yml:14-16`:
```yaml
spring:
  sql.init.mode: never       # НЕ вмикайте — seed йде через SeedDataInitializer
  liquibase.enabled: false   # НЕ вмикайте — чотири beans в code вже створені
```
Ці два рядки мають залишатись в `false`/`never` і в продакшні — інакше Spring Boot спробує власне ініціалізувати SQL/liquibase і **конфліктує** з ручними config-ками `CoreDatabaseConfig`, `IcuDatabaseConfig`, `MedicationDatabaseConfig`, `ProstheticsDatabaseConfig`.

---

## Part 1 — Перший деплой в продакшн

Цей розділ виконується **один раз** — при першому переведенні застосунку в продакшн.

### 1.1 Вимоги

| Ресурс | Вимога | Примітка |
|---|---|---|
| ОС | Ubuntu 22.04+ / Debian 12+ / RHEL 9+ | systemd у базі |
| Java | Temurin JDK 25 | `apt install temurin-25-jdk` або [Adoptium](https://adoptium.net/) |
| Node.js | 22 LTS (лише для збірки frontend) | 1 раз на збірному сервері |
| PostgreSQL | 16 (рекомендовано) | 17+ теж ок, 15 — перевірте |
| Мережа | 0.0.0.0:8085 (або :443 через проксі) | + :5432 для БД (окремий хост/сеть) |
| Диск | ≥ 50 ГБ SSD | 4 БД + WAL + бекіпи |
| RAM | ≥ 8 ГБ | 4 Hikari pools + JVM |

### 1.2 Підготовка збірки (на збільному сервері)

```bash
# 1. Клонувати і встановити залежності
git clone <repo-url> /opt/ictc && cd /opt/ictc
git checkout <tag-or-commit>

# 2. Frontend — збірка у prod-режимі
cd frontend
npm ci                                   # точні версії з package-lock.json
# VITE_API_BASE — див. 1.3; за замовчуванням '/api' (relative) — ок, якщо nginx reverse-proxy
npm run build                            # → frontend/dist

# 3. Backend — збірка JAR
cd ../backend
mvn -B clean package -DskipTests         # → backend/app/target/app-*.jar
```

**Результат:**
- `/opt/ictc/frontend/dist/` — статика (index.html, assets/…)
- `/opt/ictc/backend/app/target/app-<ver>.jar` — виконуваний JAR

Якщо збірка йде щоразу в продакшні (без збірного сервера) — встановіть Node 22 + Temurin 25 на цю ж машину і повторюйте ті ж команди.

### 1.3 Змінні оточення (production-профіль)

Повний шаблон — [Appendix A](#appendix-a--шаблони-змінних-оточення). Коротко:

| Змінна | Значення | Чому |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` | Вимикає Swagger (`springdoc.*.enabled: false` у `application.yml:163-166`), вмикає SSL-блок |
| `APP_DATASOURCE_CORE_URL` | `jdbc:postgresql://db:5432/my_fullstack_core?stringtype=unspecified&sslmode=require` | `@ConfigurationProperties("app.datasource.core")` → spring-мапінг `APP_DATASOURCE_CORE_URL` |
| `APP_DATASOURCE_CORE_USERNAME` | `ictc_app` | Не `postgres` — окремий непривілейований користувач |
| `APP_DATASOURCE_CORE_PASSWORD` | *(з vault)* | Не в yml, не в git |
| `APP_DATASOURCE_ICU_URL/USERNAME/PASSWORD` | … `my_fullstack_icu` | |
| `APP_DATASOURCE_PROSTH_URL/USERNAME/PASSWORD` | … `my_fullstack_prosth` | |
| `APP_MIS_DB_URL/USERNAME/PASSWORD` | `jdbc:sqlserver://…;databaseName=DoctorEleks;encrypt=true` | SQL Server ЛЛП; читаються лише застосунком; локально вказують на Docker `LLPLab`, у проді — збережені значення МІС |
| `APP_DATASOURCE_POOL_MAX` / `APP_DATASOURCE_POOL_MIN_IDLE` | `20` / `1` | Bounds the PostgreSQL custom datasource pools. Chained transactions begin on the core/icu/prosth managers (medication has its own SQL Server manager), and each EMF talks to a lazy connection proxy, so a connection is only checked out from the pool whose DB the request actually touches (#423); the worst case still applies to requests that write to every PG module. Min-idle is independent of max |
| `APP_JWT_SECRET` | `openssl rand -base64 64` | Обов'язковий секрет без дефолту; `JwtSecretGuard` перевіряє конфіг на старті в `prod` (A1) |
| `APP_JWT_EXPIRATION_MS` | `86400000` | Access-token TTL and cookie max-age use the same setting |
| `APP_CORS_ALLOWED_ORIGINS` | `https://supercare.superhumans.com` (кома-список) | Точний allowlist для credentialed CORS (P0 #345; wildcard заборонено boot-guard'ом); дефолт — лише localhost |
| `APP_SEED_DATA_ENABLED` | **`false`** | Критично — інакше демо-дані |
| `APP_MIS_API_BASE_URL` | *(base URL MIS)* | Єдиний MIS-клієнт, без режимів/моків; обов'язковий у local/prod, без дефолту — fail-fast на старті |
| `APP_MIS_API_TOKEN_PATH` | `/token` | Real-режим: `app.mis.api.token-path` (має починатись з `/`) |
| `APP_MIS_API_RUN_PATH` | `/api/run` | Real-режим: `app.mis.api.run-path` (має починатись з `/`) |
| `APP_MIS_API_LOGIN` / `APP_MIS_API_PASSWORD` / `APP_MIS_API_INSTALLATION_GUID` | *(з vault)* | Credentials MIS, environment-only, ніколи не логувати; у CI використовуються лише stub credentials |
| `APP_MIS_API_CONNECT_TIMEOUT_MS` / `APP_MIS_API_READ_TIMEOUT_MS` / `APP_MIS_API_TOKEN_SKEW_SEC` | `5000` / `15000` / `60` | MIS HTTP timeout and token-refresh tuning |
| `APP_SCHEDULING_DAY_CLOSE_HOUR` / `APP_SCHEDULING_ESCALATION_HOUR` | `7` / `9` | Local-hour scheduler times; systemd must set `TZ=Europe/Kyiv` |
| `APP_MAIL_FROM` / `APP_MAIL_FRONTEND_BASE_URL` | `noreply@hospital.local` / *(empty)* | Sender for ICU escalation e-mail and the absolute base URL used to build the «Відкрити карту» link; empty ⇒ link omitted |
| `APP_SCHEDULING_SIGNING_WINDOW_START` / `APP_SCHEDULING_SIGNING_WINDOW_END` / `APP_SCHEDULING_SIGNING_WINDOW_ENABLED` | `0` / `23` / `true` | Signing-window gate; defaults shown, set explicitly per deployment |
| `APP_AUDIT_RELAY_POLL_MS` / `APP_AUDIT_RELAY_BATCH_SIZE` / `APP_AUDIT_RELAY_LEASE_SECONDS` / `APP_AUDIT_RELAY_MAX_ATTEMPTS` | `1000` / `20` / `60` / `12` | Audit outbox relay tuning |
| `APP_AUDIT_RETENTION_ENABLED` / `APP_AUDIT_RETENTION_CRON` / `APP_AUDIT_RETENTION_OUTBOX_DELIVERED_DAYS` / `APP_AUDIT_RETENTION_CHUNK_SIZE` | `false` / `0 0 3 * * *` / `30` / `500` | Retention is disabled until explicitly enabled and approved; chunk size bounds each short core transaction |
| `APP_AUDIT_TRUSTED_PROXY_CIDRS` | *(empty)* | Comma-separated CIDRs whose `X-Forwarded-For` value is trusted for `AuditLog.ipAddress`; empty ⇒ every forwarded value is ignored (nginx-recorded IP only) |
| `APP_AUDIT_LEGACY_WRITE_ENABLED` | `true` | Dual-write to legacy `audit_logs`; set `false` after the backfill has been verified (§ F.2 cutover) |
| `APP_PROSTHETICS_BRAK_NOTIFICATION_*` | see application defaults | Outbox enable/from/frontend URL/poll/max-attempts/batch-size; set SMTP separately. `…_FROM` must be an address authorized for the SMTP account (issue #438) — the default domain is not owned by the account, so the mail is accepted and then rewritten/spam-filed/bounced |
| `SPRING_MAIL_HOST` / `PORT` / `USERNAME` / `PASSWORD` | реальний SMTP | Env-плейсхолдери; локальні defaults не використовувати в production |
| `LOGGING_LEVEL_ROOT` | `INFO` | Явно задавати для production |
| `LOGGING_LEVEL_COM_SUPERHUMANS` | `INFO` | Явно задавати для production; не використовувати TRACE у production |

**Правило:** жодний секрет не живе у репозиторії. Жоден секрет не живе у `application.yml` в продакшні. Усе — через `EnvironmentFile` / systemd / Vault.

### 1.4 Створення баз даних (один раз)

```sql
-- postgres.sql — виконати на продакшн-БД
CREATE ROLE ictc_app LOGIN PASSWORD '<з vault>';

CREATE DATABASE my_fullstack_core OWNER ictc_app;
CREATE DATABASE my_fullstack_icu  OWNER ictc_app;
CREATE DATABASE my_fullstack_med  OWNER ictc_app;
CREATE DATABASE my_fullstack_prosth OWNER ictc_app;

GRANT ALL PRIVILEGES ON DATABASE my_fullstack_core  TO ictc_app;
GRANT ALL PRIVILEGES ON DATABASE my_fullstack_icu   TO ictc_app;
GRANT ALL PRIVILEGES ON DATABASE my_fullstack_med   TO ictc_app;
GRANT ALL PRIVILEGES ON DATABASE my_fullstack_prosth TO ictc_app;

-- У кожній БД:
GRANT ALL ON SCHEMA public TO ictc_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON TABLES TO ictc_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON SEQUENCES TO ictc_app;
```

**Безпека:** якщо хочеться обмежити застосунок від випадкового `DROP` — можна дати `SELECT/INSERT/UPDATE/DELETE` + `CREATE` (Liquibase створює таблиці) **без** `TRUNCATE`, `ALTER` (поза створенням), `REFERENCES` (поза CREATE). Але Liquibase іноді потребує `ALTER` (наприклад, `ALTER TABLE ... ADD COLUMN`) — тоді дайте `ALTER` теж. Не давайте `SUPERUSER`.

### 1.5 MIS-інтеграція

У репозиторії **єдиний** `MisService` — `MisServiceImpl` (реальні виклики MIS API через `MisApiClient.callMethod(methodName, params)`). Моків, режимів і перемикачів немає (видалено у Phase 11, #264): `MockMisServiceImpl`, `WireMockMisServiceImpl`, `mis-wiremock/` і ключі `wiremock-enabled`/`mode` видалено з коду.

Заповніть `APP_MIS_API_BASE_URL / APP_MIS_API_LOGIN / APP_MIS_API_PASSWORD / APP_MIS_API_INSTALLATION_GUID` (шляхи — за потреби `APP_MIS_API_TOKEN_PATH / APP_MIS_API_RUN_PATH`). Клієнт сам отримує й кешує Bearer-токен (`MisAuthService`: reuse до `expires_in − skew`, один re-auth на 401); пароль/токен ніколи не потрапляють у логи чи винятки. Неповний конфіг валить старт (fail-fast, у повідомленні — лише імена ключів). MIS Data Policy абсолютна: тільки читання, передача PDF заборонена (Phase 16, #269) — PDF лишаються локально (завантаження/друк у модулях).

> **Тестовий виняток (не прод):** для E2E існує sidecar-стаб `tests/mis-stub/` (issues #297–#302) — він говорить той самий envelope-контракт, але живе **тільки** в `tests/`, у production-коді фейків немає, і в проді стаб ніколи не стартує. CI вказує той самий `MisServiceImpl` на стаб і не мапить жодного `APP_MIS_API_*`-секрету.

### 1.6 Перший запуск

```bash
# 1. Перевірити, що БД доступні (із змінними з 1.3)
source /etc/environment-file-ictc       # або EnvironmentFile у systemd

# 2. Бек-ап ПОРОЖНІХ баз (базова точка відліку — ДО першого старту)
for db in my_fullstack_core my_fullstack_icu my_fullstack_med my_fullstack_prosth; do
  pg_dump -Fc --no-owner --no-privileges "$db" > /backup/$(date +%Y-%m-%d)-initial-${db}.dump
done

# 3. Запустити
java -Xms1g -Xmx2g -jar /opt/ictc/backend/app/target/app-*.jar \
     --spring.profiles.active=prod

# 4. Стежити вилів — очікуємо:
#   [main] ... Running Spring Boot ...
#   [main] Core liquibase: liquibase changelog db.changelog-master-core.yaml ...
#   [main] Liquibase: ChangeSet core/001-initial.sql::split-core:1::... ran successfully
#   [main] Liquibase: ChangeSet core/015-users-id-identity.sql::split-core:16 ran successfully
#   ... (усі changeset-и)
#   [main] ... Started IcuPatientChartApplication in X.XXX seconds
#
# users.id стає справжнім identity-стовпцем (GENERATED BY DEFAULT AS IDENTITY).
# Після міграції послідовність має бути СПРАЦУ за MAX(users.id):
#   SELECT last_value, (SELECT MAX(id) FROM users) FROM users_id_seq;
# Якщо значення менше за MAX(id) — наступний сід упаде з
# "duplicate key value violates unique constraint users_pkey" і контекст не
# підніметься. Ремонт (без зміни коду):
#   SELECT setval('users_id_seq', GREATEST(COALESCE(MAX(id),0),1), true) FROM users;
```

**Час старту першого разу** — до 60-90 сек (Liquibase створює ~30 таблиць у 4 БД + індекси, `PermissionService` сіє RBAC). Наступні разів — ~15-25 сек.

### 1.7 Smoke-перевірка (перший день)

```bash
# 1. API доступний
curl -s https://domain/api/patients -H "Authorization: Bearer <token>" | head -c 200

# 2. RBAC засіяний
psql -d my_fullstack_core -c "SELECT code, category FROM permissions ORDER BY category, code;"
psql -d my_fullstack_core -c "SELECT role, count(*) FROM role_permissions GROUP BY role ORDER BY role;"

# 3. Користувачі — в проді має бути РЕАЛЬНИй список, не doctor1/nurse1
psql -d my_fullstack_core -c "SELECT login, role, full_name FROM users ORDER BY login;"

# 4. Базові сценарії
#   - Логін (через UI)
#   - Створення епізоду
#   - Введення vitals
#   - Підпис
#   - Генерація PDF
#   - Перегляд журналу аудиту (admin)

# 5. Перевірити, що сід NOT засіяний (якщо APP_SEED_DATA_ENABLED=false)
psql -d my_fullstack_icu -c "SELECT count(*) FROM episodes;"     # 0 або лише ваші
psql -d my_fullstack_core -c "SELECT login FROM users;"          # лише реальні
```

### 1.8 Реверс-проксі (nginx)

Шаблон — [Appendix C](#appendix-c--nginx-reverse-proxy). Ключові моменти:
- TLS термінує nginx (Let's Encrypt, DNS-01 через Cloudflare API, epic #344); вбудований SSL застосунку вимкнено, backend — plain HTTP на `:8085` (P0 #345).
- `proxy_set_header X-Forwarded-For $remote_addr;` — **перезапис, не апенд** (#361): `$proxy_add_x_forwarded_for` залишав клієнтські підроблені XFF-записи попереду справжнього IP, а `forward-headers-strategy: framework` брав перше значення → ключ лок-ауту (`ip|login`) та `AuditLog.ipAddress` були керованими клієнтом. `$remote_addr` — це socket peer, який nginx реально бачив.
- `app.audit.trusted-proxy-cidrs` (`APP_AUDIT_TRUSTED_PROXY_CIDRS`) — app-рівень захисту тим самим правилом: XFF читається тільки від довіреного peer, і береться **правий** недовіренений запис ланцюга, не лівий (лівий — клієнтський).
- `X-Forwarded-Proto https` — інакше `jwt` cookie вийде без `Secure` (P0 #345).
- `client_max_body_size` — для завантаження evidence-файлів у prosthetics (10 МБ ліміт у `EvidenceFileService`).
- Бекенд слухає `:8085` у всіх інтерфейсах — тримайте `ufw`/мережевий ACL так, щоб ззовні був доступний лише nginx (residual #356); `server.address` у `application.yml` може обмежити прив'язку до loopback, якщо топологія це дозволяє.
- **Таймінг логіну (#366):** кожен невдалий логін платить один cost-10 BCrypt
  (`AuthService.payBcryptCost`) — незалежно від гілки (LOCAL/направленья LDAP/NULL-хеш),
  тож час відповіді не класифікує тип акаунта. Прийнятый residual: мережева латентність
  LDAP-bind'a (каталог у корпоративній мережі) залишається — вона неусувна без
  навмисного уповільнення happy-path.
- **Відмова core-БД при живих токенах (#367):** обраний режим — uniform fail-closed
  401. Перевірка користувача в `JwtAuthenticationFilter` ловить `DataAccessException`,
  пише best-effort audit (`AUTH_USER_STORE_UNAVAILABLE`; сам audit теж може бути мертвий —
  і це проковтується) і пропускає запит неавтентифікованим. Жодних 500 з фільтра:
  клієнти з валідними токенами бачать той самий 401, що й з невалідним токеном. Не 503:
  різні статуси для різних підкласів збою розкривають топологію і ламають фронтенд-обробку.

### 1.9 Перевірка з'єднання з MIS

Єдиний `MisServiceImpl` (1.5) ходить у реальний MIS API:
```bash
# У логі бекенду — стежу:
#   INFO  c.s.mis.MisServiceImpl  - MIS call: spiPatientProsthesCheck ...
#   INFO  ... response: 200 OK  (X ms)
```
Якщо MIS недоступний — застосунок не падає (всі `MisService` методи обороняють помилки → `Optional.empty()`), але UI не покаже пацієнтів; діагностику дають backend-логи та `app.mis.api.*` settings (mock error simulation no longer exists).

---

## Part 2 — Як вносити зміни, що потребують змін у БД

**Це головний розділ.** Він описує повний цикл: від «потрібна нова колонка» до «в продакшні вже працює» і «як відкочитись, якщо пішла не так».

### 2.1 Бетонне правило: ніколи не редагуйте застосований changeset

**Чому це неможливо:**
1. Liquibase зберігає **checksum** кожного застосованого changeset у таблицю `DATABASECHANGELOG` кожної БД.
2. При наступному старті він повторює checksum. Якщо SQL-файл змінився — `ChecksumMismatchException` і **застосунок не стартує**.
3. Ручне правки `DATABASECHANGELOG` (видалити рядок, «перезастосувати») руйнує аудиторський слід і, в гіршому випадку, повторює DDL, яке містить `--rollback` — `DROP TABLE`. **Не робіть.**

**Єдиний легальний шлях — новий файл, новий changeset-ідентифікатор:**

```
db/changelog/core/006-<опис>.sql                              ← НОВИЙ ФАЙЛ
db/changelog/db.changelog-master-core.yaml                   ← +1 рядок include
```

### 2.2 Шаблон changeset-у (production-safe)

```sql
--liquibase formatted sql

--changeset split-core:6
--comment Опис: додаємо колонку group_code до permissions
--author: v.yamnyi
ALTER TABLE permissions ADD COLUMN IF NOT EXISTS group_code VARCHAR(64);

--changeset split-core:7
--comment Задати group_code для існуючих рядків (backfill)
UPDATE permissions SET group_code = 'clinical'
WHERE category = 'Клінічні операції' AND group_code IS NULL;

UPDATE permissions SET group_code = 'admin'
WHERE category = 'Адміністрування' AND group_code IS NULL;

--changeset split-core:8
--comment Тепер можемо зробити NOT NULL
ALTER TABLE permissions ALTER COLUMN group_code SET DEFAULT 'clinical';
ALTER TABLE permissions ALTER COLUMN group_code SET NOT NULL;
CREATE INDEX IF NOT EXISTS idx_permissions_group_code ON permissions (group_code);

--rollback (для changeset:6)
-- ALTER TABLE permissions DROP COLUMN IF EXISTS group_code;
```

**Правила production-safe SQL:**

| Правило | Приклад | Чому |
|---|---|---|
| **Ідемпотентність** | `ADD COLUMN IF NOT EXISTS`, `ON CONFLICT DO NOTHING` | Може запуститись і на «свіжій» і на «живій» БД |
| **Один changeset = один логічний крок** | `ADD COLUMN` ≠ `UPDATE backfill` ≠ `SET NOT NULL` | `rollback` = один крок; простіше діагностика |
| **`UPDATE/DELETE` з обов'язковим `WHERE`** | `WHERE category='...' AND group_code IS NULL` | Без `WHERE` — вся таблиця |
| **Не `DROP COLUMN/TABLE` одразу** | Див. 2.4 | Backwards-compat з кодом |
| **`CONCURRENTLY` для великих індексів** | `CREATE INDEX CONCURRENTLY` | Не блокує записи (але не працює в транзакції) |
| **Обов'язковий `--rollback`** | Див. вище | Для dev + документаційне значення |
| **UTF-8** | Скрипт — UTF-8 без BOM | `file scripts/*.sql` має показати `UTF-8 Unicode text` |
| **`ON CONFLICT DO NOTHING` на INSERT** | Див. `core/003` | Сид-скріпти вже існують |

**Часті помилки, яких треба уникати:**

- ❌ Редагувати `core/003-role-permissions.sql`, додавши `('PRESCRIPTION_LIST_CREATE', ...)` в INSERT. Правильно — **новий** `core/006-*.sql` з INSERT (див. існуючий `core/005`).
- ❌ `UPDATE permissions SET category = 'Клінічні'` без `WHERE`.
- ❌ Двічі використати `split-core:5`. Правильно — 5, 6, 7.
- ❌ Забути додати `include` у `db.changelog-master-core.yaml` — liquibase просто не побачить новий файл (silent-fail). **Завжди перевіряйте:**
  ```bash
  ls backend/common/src/main/resources/db/changelog/core/   # к-сть файлів
  grep -c "include:" backend/common/src/main/resources/db/changelog/db.changelog-master-core.yaml
  # має бути однаково (кожний файл = один include)
  ```

### 2.3 Повний цикл «зміна БД → продакшн»

```
┌─────────────────────────────────────────────────────────┐
│ STEP 1  PRE-FLIGHT (локально, без тестів)               │
│   - mvn compile (backend)                               │
│   - npm run lint + npx tsc --noEmit (frontend)          │
│   - Огляд changeset: ідемпотентний? --rollback є?       │
│     WHERE є в UPDATE/DELETE?                             │
└─────────────────────────────────────────────────────────┘
                          ↓
┌─────────────────────────────────────────────────────────┐
│ STEP 2  РЕАЛІЗАЦІЯ (feature branch)                     │
│   a. db/changelog/<mod>/0NN-<опис>.sql  (новий файл)    │
│   b. db.changelog-master-<mod>.yaml     (+1 include)    │
│   c. Java-код, що використовує нову схему (entity/DTO)  │
│   d. Тести (CI) + інтеграційний тест на порожню БД      │
└─────────────────────────────────────────────────────────┘
                          ↓
┌─────────────────────────────────────────────────────────┐
│ STEP 3  CI (GitHub Actions)                             │
│   - format-check   : Checkstyle + oxlint + tsc          │
│   - backend-test   : mvn clean test (Postgres service)  │
│   - backend-int:   : mvn test -Pintegration-test        │
│   - frontend-test  : Vitest + build                     │
│   - e2e-test       : Playwright 59 spec / 11 проектів   │
│   Усі 6 джобів — green.                                  │
└─────────────────────────────────────────────────────────┘
                          ↓
┌─────────────────────────────────────────────────────────┐
│ STEP 4  MERGE → TAG / RELEASE                           │
│   - git tag v1.X.Y                                       │
│   - CI-джоб build створює jar + dist артефакти          │
└─────────────────────────────────────────────────────────┘
                          ↓
┌─────────────────────────────────────────────────────────┐
│ STEP 5  ВІДСТУП У ПРОДАКШН (див. Part 3)                │
│   1. pg_dump ×4 + changelog snapshot                     │
│   2. Drain traffic (демонстрація / rolling)              │
│   3. Запуск нового JAR                                   │
│   4. Liquibase: нові changeset-и SUCCESS                 │
│   5. Smoke-перевірки                                     │
│   6. Якщо fail → rollback (Appendix E)                   │
└─────────────────────────────────────────────────────────┘
                          ↓
┌─────────────────────────────────────────────────────────┐
│ STEP 6  ПІСЛЬ-ПЕРВІРКИ (через 1-24 год)                 │
│   - SELECT * FROM DATABASECHANGELOG WHERE id='<новий>';  │
│   - Бізнес-метрики: логини, помилки, latency            │
│   - Перевірити, що новий функціонал дійсно працює       │
└─────────────────────────────────────────────────────────┘
```

### 2.4 Backwards/forwards compatibility (коли не одночасний деплой)

| Сценарій | Покроково |
|---|---|
| **Додати колонку** | 1) `ADD COLUMN ... NULL` (або `DEFAULT`) 2) Код-реліз, який пише 3) Наступний реліз: `SET NOT NULL` |
| **Переіменувати колонку** | Не `ALTER RENAME`. Додати нову → `UPDATE` копію → код читає нову → **наступний** реліз: `DROP COLUMN old` |
| **Перевести тип** | Те саме: нова колонка → copy → переключити код → DROP old. `ALTER TYPE` на великій таблиці — дорогий + блокує |
| **Додати індекс** | `CREATE INDEX CONCURRENTLY` — не блокує записи |
| **Видалити колонку/таблицю** | Реліз N: код перестає читати. Реліз N+1: DROP. Між ними — спостереження (≥ 1 тиждень) + перевірка по `pg_stat_user_tables.n_tup_read` |
| **Новий RBAC permission** | Новий changeset `INSERT INTO permissions ... ON CONFLICT (code) DO NOTHING`; гранти — Java-сід (`PermissionService`) або changeset `INSERT INTO role_permissions ... ON CONFLICT DO NOTHING` |

### 2.5 Ролбек (коду, без відкату БД)

**Ключова річ:** лічильник у `DATABASECHANGELOG` **не повертається назад** сам по собі. Три шляхи:

| Шлях | Коли | Ризик |
|---|---|---|
| **`pg_restore` з бек-апу** (перед деплоєм) | Кратковчасна відправа + новий changeset «зламаний» | Низький — зберігає точну точку |
| **Forward-fix** (новий changeset, який «скасовує» зміну) | Зміни «не зламані», але неправильні | Низький — ідемпотентно |
| **`liquibase:rollback` / `rollbackCount`** | Тільки в dev, **не** в прод | Високий — `--rollback` SQL не повертає дані; `DROP TABLE` у rollback-скрипті |

**Продакшн-ролбек = `pg_restore` + старий JAR.** Ніяких `liquibase:rollback` у продакшні.

> **Відомо небезпечні rollback-скрипти (#390, item 5)** — навіть у dev ганяти тільки через `rollback-count-sql` dry-run на scratch-БД, ніколи напряму:
> - `core/004` (`audit_logs.entity` shrink 255→100): впаде, якщо хоч один збережений URI довший за 100 — саме та умова, що мотивувала розширення;
> - `prosth/005:48`: перестворює `uq_flow_instances_active_order` БЕЗ BRANCHED-виключення — впаде на будь-якій БД після #208;
> - `prosth/003:38-40`: конверсія UUID через `USING NULL` — затирає всі patient-прив'язки (деструктивно за дизайном).
> SQL-файли свідомо НЕ чіпаємо (checksum applied-changeset'ів); guard-pattern (`DO $$ ... RAISE EXCEPTION`, як у `core/007`) — тільки для нових changeset'ів.

### 2.6 Приклад: повний workflow (конкретний кейс)

> **Задача:** додати колонку `assigned_to_login` у `prescription_items` (med-БД) і прив'язати до користувача, який додав предмет.

```
1. Feature branch
2. backend/common/src/main/resources/db/changelog/med/
     002-prescription-item-assigned-to.sql   (новий)
   --liquibase formatted sql
   --changeset split-med:2
   --comment Add assigned_to_login to prescription_items
   ALTER TABLE prescription_items
     ADD COLUMN IF NOT EXISTS assigned_to_login VARCHAR(64);

   --changeset split-med:3
   --comment Backfill: assign to the user who created the item (created_by → login)
   UPDATE prescription_items pi
      SET assigned_to_login = u.login
      FROM users u
     WHERE pi.created_by = u.id
       AND pi.assigned_to_login IS NULL;

   --changeset split-med:4
   --comment Enforce + index
   ALTER TABLE prescription_items ALTER COLUMN assigned_to_login SET NOT NULL;
   CREATE INDEX CONCURRENTLY IF NOT EXISTS
     idx_prescription_items_assigned_to
     ON prescription_items (assigned_to_login);

   --rollback (split-med:2)
   DROP INDEX IF EXISTS idx_prescription_items_assigned_to;
   ALTER TABLE prescription_items DROP COLUMN IF EXISTS assigned_to_login;
```

```
3. db.changelog-master-med.yaml: +1 include
4. Med entity: @Column(name="assigned_to_login") String assignedToLogin;
   + DTO + controller + frontend type
5. mvn compile OK, tsc OK, oxlint OK
6. git push → CI 6 jobs green
7. Merge to main, tag v1.x.y
8. pg_dump × 4 (backup-before-release-v1.x.y)
9. systemd: systemctl restart ictc
10. У логі:
     Liquibase: ChangeSet med/002-prescription-item-assigned-to.sql::split-med:2 ran successfully
     Liquibase: ChangeSet ... split-med:3 ran successfully
     Liquibase: ChangeSet ... split-med:4 ran successfully
11. Перевірка:
     psql -d my_fullstack_med -c "SELECT count(*) FROM prescription_items WHERE assigned_to_login IS NULL;"  -- 0
     psql -d my_fullstack_med -c "SELECT * FROM DATABASECHANGELOG WHERE id IN ('split-med:2','split-med:3','split-med:4');"
12. Smoke-тести: створити листок, додавати предмет — `assigned_to_login` заповнений
```

**Якщо пішла не так на кроці 10** (наприклад, `UPDATE` без `WHERE` через одрук):
```bash
systemctl stop ictc
pg_restore -c -d my_fullstack_med backup-before-release-v1.x.y.dump
# Відкотити changeset у DATABASECHANGELOG НІ (він не застосовувався — він у fail)
systemctl start ictc  # старий JAR — changeset не застосовувався, DATABASECHANGELOG чистий
# Або: відкотити код в git, зібрати старий JAR, pg_restore, запуск
```

---

## Part 3 — Запобігання втраті даних

### 3.1 Слой 1: резервні копії (обов'язково, до першого деплою)

**Політика 3-2-1:** 3 копії, 2 різні середовища, 1 offsite.

```
📍 Локально (prod-сервер)             — /var/lib/ictc/backups/   (7 днів)
📍 Інший сервер / NAS                 — rsync                   (4 місяці)
📍 Offsite (S3 / B2 / інша дата-центр) — minio / rclone          (1 рік)
```

**Щоденний `pg_dump -Fc`** — [Appendix D](#appendix-d--щоденний-backup-job). Коротко:

```bash
TS=$(date +%Y%m%d-%H%M%S)
for db in my_fullstack_core my_fullstack_icu my_fullstack_med my_fullstack_prosth; do
  pg_dump -Fc --no-owner --no-privileges "$db" > "${BAK}/${db}_${TS}.dump"
  gzip -f "${BAK}/${db}_${TS}.dump" && mv "${BAK}/${db}_${TS}.dump.gz" "${BAK}/${db}_${TS}.dump"
  # Ротація: 7 щоденних
  ls -1t "${BAK}/${db}_"* | tail -n +8 | xargs -r rm -f
done
```

**Чомусь `pg_dump -Fc` (custom format), не `-p` (plain):**
- `pg_restore` може відновити **окремі таблиці** — зручно для діагностики.
- Паралельне відновлення швидше.
- Не залежить від версії `psql` (plain-скрипти можуть містити `SET`-інструкції, які розбігаються).

### 3.2 Слой 2: PITR (Point-In-Time Recovery) — для медичного застосунку

**Карта інтенсивної терапії** — це медичний застосунок (§ТЗ 1.0). Втрати навіть 1 години даних = ризик для пацієнта.

**Рекомендація:** включіть WAL-архівування:

```
# postgresql.conf
wal_level = replica
archive_mode = on
archive_command = 'test ! -f /var/lib/pg-wal/%f && cp %p /var/lib/pg-wal/%f'
max_wal_senders = 4
```

Далі — `pg_basebackup` + `pg_rewind` для standby, або `pgBackRest` (рекомендовано) / `Barman` / `wal-g` для повноцінного PITR.

**Мінімум для продакшну на початку:** `pg_dump` × 4 щодня з ротацією та перевіреним offsite-копіюванням **або** `pgBackRest` з повним щодня + інкрементальним щогодини.

### 3.3 Слой 3: перш ніж деплой (чек-лист)

Кожного разу перед деплоєм — **обов'язково**:

```bash
# 1. Бек-ап усіх 4 БД
TS=$(date +%Y%m%d-%H%M%S)
for db in my_fullstack_core my_fullstack_icu my_fullstack_med my_fullstack_prosth; do
  pg_dump -Fc --no-owner --no-privileges "$db" > "/backup/pre-deploy-${TS}-${db}.dump"
done

# 2. Перевірка інтегритету dumps
pg_dump --version
for f in /backup/pre-deploy-${TS}-*.dump; do
  pg_restore --list "$f" > /dev/null && echo "OK: $f" || echo "FAIL: $f"
done

# 3. Сніпшот DATABASECHANGELOG (для діагностики)
for db in my_fullstack_core my_fullstack_icu my_fullstack_med my_fullstack_prosth; do
  psql -d "$db" -c "\dt" > "/backup/pre-deploy-${TS}-${db}-tables.txt"
  psql -d "$db" -c "SELECT id, author, filename, EXTRACT(EPOCH FROM dateexecuted) AS ts FROM DATABASECHANGELOG ORDER BY dateexecuted;" \
        > "/backup/pre-deploy-${TS}-${db}-changelog.txt"
done

# 4. (Бажано) WAL-архів у safe-статусі
pg_basebackup --check > /dev/null && echo "WAL archive OK"
```

**Що робити **не** можна перед деплоєм:**
- ❌ «Ну, changeset-и ідемпотентні, бек-ап не потрібен» — **потрібен**.
- ❌ «Я просто перевірю `SELECT count(*)`» — **потрібен повний dump** (інакше не відновите).
- ❌ «Я зроблю бек-ап після успішного деплою» — тоді якщо деплой «поїхав», **нема** чого відновлювати.

### 3.4 Слой 4: в самому застосунку

| Механізм | Стан у коді | Продакшн |
|---|---|---|
| `@Transactional` + JPA optimistic locking (`@Version`) | ✅ | ✅ |
| `AuditLog` (кожна зміна) | ✅ | ✅ + ретеншн (див. 3.6) |
| `DocumentLockedException` (підписані дні) | ✅ | ✅ |
| `ConstraintViolationException` (JSR-380) → 400 | ✅ | ✅ |
| `VersionConflictException` → 409 | ✅ | ✅ |
| Слід «чию помилку ми зловили» | через `AuditLog.ipAddress` (§79) | + `X-Forwarded-For` у nginx |
| Soft-delete аудиту (§81) | `isDeleted` + `findAllActive()` | ✅ |
| RBAC seed only-once | `PermissionService.seedIfEmpty` | ✅ |
| Seed-data gate | `app.seed-data.enabled` | **`false`** |
| MIS API settings | `app.mis.api.*` (`APP_MIS_API_*` env) | **set** — the single `MisServiceImpl` fails startup (fail-fast) if incomplete |
| `spring.liquibase.enabled` | `false` (у yml) | **`false`** |
| `spring.sql.init.mode` | `never` (у yml) | **`never`** |
| Hibernate DDL | `none` | **`none`** |

### 3.5 Слой 5: мережа / доступ

- **БД за вайфаями:** `listen_addresses = 'localhost'` + окремий хост у приватній мережі. Ніколи не :5432 з публічного IP.
- **TLS:** `?sslmode=require` в JDBC URL + `ssl = on` в `postgresql.conf`.
- **Окремий користувач:** `ictc_app` без `SUPERUSER`, без `TRUNCATE` (якщо можливе).
- **Вогон-стін:** лише :443 (reverse proxy) до застосунку; :8085 — всередині; :5432 — лише між серверами.
- **SSH-keys, не паролі;** `fail2ban` для SSH; `ufw` / `nftables`.

### 3.6 Ретеншн / archiving

| Що | Ретеншн | Примітка |
|---|---|---|
| `audit_logs` | 2 роки (ТЗ §81) | Щомісечний архів → `audit_logs_archive_YYYYMM` |
| `generated_pdfs` (fileData byte[]) | На скільки дозволяє ТЗ | Розглядати міграцію на S3/MinIO — `byte[]` у БД = дорогі бек-апи |
| `evidence_files` (prosth) | 10 МБ ліміт | Розділити на окрему БД / object storage |
| `hourly_records` | 5 років (медикаменти) | + archiving |
| `prescription_executions` | 5 років | |
| `WAL-архів` | 30 днів | Потім → cold storage |

### 3.7 Перевірка «а що, якщо…» (щомісячний drill)

```bash
# 1. Створити scratch-БД
CREATE DATABASE ictc_drill OWNER ictc_app;

# 2. Відновити останній dump
pg_restore -d ictc_drill /backup/last-good-my_fullstack_icu.dump

# 3. Перевірити ключові таблиці
psql -d ictc_drill -c "
  SELECT 'episodes' AS t, count(*) FROM episodes
  UNION ALL SELECT 'clinical_days', count(*) FROM clinical_days
  UNION ALL SELECT 'hourly_records', count(*) FROM hourly_records
  UNION ALL SELECT 'prescription_lists', count(*) FROM prescription_lists;"

# 4. Спробувати запуск застосунку на ЦЮ БД (перевірити, що Liquibase не валить)
APP_DATASOURCE_ICU_URL=jdbc:postgresql://localhost:5432/ictc_drill java -jar app.jar

# 5. Прикрити
DROP DATABASE ictc_drill;
```

**Якщо drill fail** — у вас немає бек-апів, навіть якщо файли є. Файл ≠ бек-ап.

### 3.8 Що **не** робити в продакшні

- ❌ Ручну `psql`-DDL поза changeset-ами («швидко додамо колонку, завтра допишемо changeset»).
- ❌ Редагувати застосований changeset.
- ❌ Дуже важкі `UPDATE` / `DELETE` без `WHERE`.
- ❌ `DROP COLUMN` / `DROP TABLE` в першій релізії, де її ще читає код.
- ❌ `TRUNCATE` (навіть «пусту таблицю») — втратите WAL-позицію.
- ❌ `VACUUM FULL` у робочий час — блокує все, тривалий час.
- ❌ `REINDEX` без `CONCURRENTLY`.
- ❌ Запускати з `APP_SEED_DATA_ENABLED=true` (навіть «разок»).
- ❌ `--liquibase.rollback` у продакшні.
- ❌ Ручне правки `DATABASECHANGELOG` таблиці.
- ❌ Додавати `@SpringBootTest`-тести, які **не** transactional (вони пишуть у БД).

---

## Part 4 — Оперативні процедури (повсякденні)

### 4.1 Щоденно (автоматизуються)

| Час | Що | Хто |
|---|---|---|
| 02:00 | `pg_dump -Fc` ×4 | cron/systemd-timer |
| 02:30 | rsync → NAS | cron |
| 03:00 | rclone → S3/B2 | cron |
| 04:00 | WAL-архів (якщо PITR) | postgres |
| 06:00 | Перевірка диска (df -h) | cron + алерт |
| 06:00 | Перевірка `pg_stat_activity` (длугі запити) | cron + алерт |
| 12:00 | Перевірка `DATABASECHANGELOG` (нові changeset-и?) | cron |
| 18:00 | Перевірка `audit_logs` (аномальна активність) | analyst |

### 4.2 Щотижня (вручну)

- [ ] Огляд alert-ів (Prometheus / Grafana — якщо є)
- [ ] `EXPLAIN ANALYZE` топ-10 запитів — де-нормалізувати / індексувати
- [ ] Перевірка, що `audit_logs` не «з'їдає» диск
- [ ] Огляд `pg_stat_user_tables` — які таблиці пишуться, які читаються (для майбутнього archiving)

### 4.3 Щомісяця (вручну)

- [ ] **Restore drill** (3.7) — **обов'язково**
- [ ] Огляд RBAC matrix — хто що має
- [ ] `pg_basebackup --check` (якщо PITR)
- [ ] Огляд ліцензій / сертифікатів (TLS, Java)
- [ ] Огляд `users` — хтось новий? хтось пішов?

### 4.4 Щоквартали (вручну)

- [ ] Security-audit: `pg_hba.conf`, `ufw`, `fail2ban`, `openssl s_client` на TLS
- [ ] `pg_upgrade` (якщо PostgreSQL оновлюється) — **test first on a clone**
- [ ] Огляд ТЗ — чи не з'явились нові вимоги до ретеншну
- [ ] Chaos drill: вимкнення prod-БД на 30 сек → чи правильно поводиться застосунок (Hikari pool? reconnect? retry?)

### 4.5 Навіщо потрібен «runbook за 5 хвилин» (для deжурного)

Якщо система «пішла» — перші 5 хвилин:

```
1. Перевірити health: curl -f https://domain/api/health
2. Перевірити лог: journalctl -u ictc --since "5 min ago" | tail -50
3. Перевірити БД: psql -d my_fullstack_core -c "SELECT 1" → OK?
4. Перевірити CPU/RAM: top, free -h
5. Якщо БД «заклинила» → pg_stat_activity — які сесії? KILL longest.
6. Якщо застосунок «заклинило» → systemctl restart ictc (без бек-апу — це код, не дані)
7. Якщо дані «зламано» → НЕ restart! → див. Appendix E (rollback)
```

---

## Part 5 — FAQ (типові питання)

**Q: Я можу просто зробити `pg_dump` і закинути в S3?**
A: Так для **копії**. Для **PITR** — ні, потрібен WAL-архів (3.2). Для медичного застосунку — мінімум PITR.

**Q: А якщо я «просто» додам колонку вручну через psql, а changeset допиши завтра?**
A: Ні. Liquibase на наступному старті **не** побачить цю зміну (checksum збігається, бо changeset не застосовувався). Але при наступному changeset-і (наприклад, `ADD INDEX ON new_column`) — liquibase **не знає** про колонку, бо вона не у changeset-і. Результат: непередбачувані стану на різних серверах (хто який changeset застосував). **Завжди changeset → git → CI → деплой.**

**Q: Я змінив `003-role-permissions.sql`, додавши новий рядок у INSERT. Чому це «погано»?**
A: Чому це «погано», пояснено в 2.1. Коротко: (1) checksum зламається, (2) ви не знаєте, хто і коли додав, (3) ви порушуєте аудиторський слід, (4) `ON CONFLICT DO UPDATE` (який у `003`) перезапише label/description, які хтось вручну змінив — втрата даних.

**Q: А `ON CONFLICT DO UPDATE` у `003` — це безпечно?**
A: У dev-середовищі — так (це як «auto-heal» від кириличного break в `data-med.sql`, див. AGENTS.md). У продакшні — **небезпечно**, бо: (1) перезаписує `label`/`description`, які оператор міг вручну відредагувати, (2) `ON CONFLICT DO UPDATE` = «ти не знав, що там уже було». Нові changeset-и **завжди** `ON CONFLICT DO NOTHING`.

**Q: Я хочу повернути стару версію застосунку. Як?**
A: `systemctl stop ictc; pg_restore -c -d ...; systemctl start ictc` (старий JAR). Детальніше — [Appendix E](#appendix-e--rollback-runbook).

**Q: Я хочу додати RBAC permission. Через UI чи через SQL?**
A: **Через UI** (admin → «Доступи та ролі» → toggle). UI викликає `PUT /api/admin/permissions`, який пише у `role_permissions` + аудитує. **Поза UI** — тільки якщо ви сидите за `psql` і точно знаєте, що робите (наприклад, при першому сіді). За замовчуванням `PermissionService.seedIfEmpty` створює matrix — не чіпайте його вручну, якщо не розбираєтесь.

**Q: А якщо я «просто» зроблю `ALTER TABLE ... ADD COLUMN` через psql у продакшні — і все?**
A: Так — і **втрата** синхронізації з іншими серверами (якщо є) + втрата аудиторського слід + checksum-конфлікт при наступному changeset-і. Правильний шлях — changeset (2.2).

**Q: Лічильник `DATABASECHANGELOG` — я можу видалити рядок і «перезастосувати»?**
A: Ні. Це те саме, що «видалити рядок з журналу аудиту». Правильно — forward-fix (2.5).

**Q: А якщо changeset-файл «зламаний» через одрук (UPDATE без WHERE)?**
A: (1) Не запускати знову. (2) `pg_restore` з 3.3. (3) Поправити в git. (4) Знову CI → деплой. **Не** правити `DATABASECHANGELOG`.

**Q: Як перевірити, що всі changeset-и застосовано?**
A: `SELECT id, author, filename, dateexecuted FROM DATABASECHANGELOG ORDER BY dateexecuted;` — має бути рівна к-сть з `grep -c "changeset" db/changelog/<mod>/*.sql`.

**Q: А якщо в продакшні вже є дані, а в новому changeset-і `INSERT INTO permissions VALUES ('NEW_CODE', ...)` — і я запущу з `APP_SEED_DATA_ENABLED=true`?**
A: `data-core.sql` має `ON CONFLICT (id) DO NOTHING` (для `users`) + `ON CONFLICT (code) DO UPDATE` (для `permissions`) → перезапише label/description. **Вимкніть seed в проді**, інакше — втрата вручних змін.

**Q: Скільки часу тримає перший запуск з liquibase?**
A: 30-90 сек на порожній БД (4 БД × ~6 changeset-ів + index creation). Наступні — 15-25 сек (лише checksum-перевірки).

**Q: А якщо я «просто» видалю файл `data-*.sql` — і все?**
A: Ні. `SeedDataInitializer` — `@ConditionalOnProperty(app.seed-data.enabled=true, matchIfMissing=true)`. Вимкніть через змінну, не видаляйте файл (dev-середовище ще потребує).

**Q: Я хочу зробити PITR, але PostgreSQL 16 вже «старий»?**
A: PostgreSQL 16 — LTS, підтримується до 2028. Питання не «старий», а «чи є WAL-архів». Див. 3.2.

**Q: А `liquibase.enabled: false` у `application.yml` — це безпечно?**
A: Так. Spring Boot **не** автоматично запускає liquibase — 4 ручні beans (`coreLiquibase` тощо) роблять це. `spring.liquibase.enabled` стосується **автоматичного** запуску, якого ми не використовуємо.

**Q: А `spring.sql.init.mode: never`?**
A: Те саме — ми не використовують `schema.sql` / `data.sql` (Spring Boot SQL init). Seed — через `SeedDataInitializer`.

**Q: А «multi-datasource» — це надійно?**
A: Так — кожен модуль має свій EMF, свій transaction manager, свої repository. Не перемішуйте — ArchUnit (`ModuleBoundaryTest`) стежить, що `medication-sheet` не імпортує `icu-chart`.

**Q: А якщо я «просто» запущу два JAR (rolling) — і один на старій схемі, один на новій?**
A: Це «двостені» (two-tier) деплой. **Можна**, ТІЛЬКИ якщо зміна схемі backwards-compatible (2.4). Коли змінюється структура (наприклад, `DROP COLUMN`), **не** можна — один JAR читає колонку, якої немає в БД іншого.

**Q: А якщо я хочу зробити blue-green?**
A: Дві повні інстанси (JAR + БД). DNS-переключення. Довго + дорого, але найнадійніше. Для медичного застосунку — розгляньте.

**Q: А якщо я хочу zero-downtime?**
A: Backwards-compatible changes (2.4) + rolling + health-check. **Не** `DROP COLUMN` у першій релізії.

**Q: А якщо я хочу `pg_upgrade`?**
A: 1. Backup. 2. `pg_basebackup` на новий сервер. 3. `pg_upgrade` (offline) / `pglogical` (online). 4. Переключення DNS. **Test first.**

**Q: А якщо я хочу вимкнути Swagger в проді?**
A: `SPRING_PROFILES_ACTIVE=prod` вже вимикає (див. `application.yml` prod-профіль, `springdoc.api-docs.enabled: false` → `swagger-ui.enabled: false`).

**Q: А моки MIS у проді — це «так»?**
A: Ні, і їх більше не існує: `MockMisServiceImpl`/`WireMockMisServiceImpl` видалено (Phase 11, #264). Єдиний `MisServiceImpl` ходить у реальний MIS; без `APP_MIS_API_*` застосунок валить старт (fail-fast). Єдиний виняток — E2E sidecar-стаб `tests/mis-stub/` (issues #297–#302): він існує тільки в `tests/`, у проді ніколи не стартує, і прод-відповіді завжди йдуть з реального MIS.

---

## Appendix A — Шаблони змінних оточення

### A.1 `/etc/environment-file-ictc` (systemd `EnvironmentFile=`)

```bash
# === Supercare — PRODUCTION ===
# Вимірювання: APP_DATASOURCE_CORE_URL → app.datasource.core.url
# (spring boot relaxed binding: _ → ., uppercase)

# --- Profile ---
SPRING_PROFILES_ACTIVE=prod

# --- Datasources (4 БД) ---
# socketTimeout=60 (сек) обриває зависший socket-читання; без нього зависший
# запит тримає з'єднання пулу нескінченно (з'єднання chain-транзакції ×4).
APP_DATASOURCE_CORE_URL=jdbc:postgresql://db.internal:5432/my_fullstack_core?stringtype=unspecified&sslmode=require&socketTimeout=60
APP_DATASOURCE_CORE_USERNAME=ictc_app
APP_DATASOURCE_CORE_PASSWORD=<з vault>

APP_DATASOURCE_ICU_URL=jdbc:postgresql://db.internal:5432/my_fullstack_icu?stringtype=unspecified&sslmode=require&socketTimeout=60
APP_DATASOURCE_ICU_USERNAME=ictc_app
APP_DATASOURCE_ICU_PASSWORD=<з vault>

# Medication sheet (SQL Server, real MIS DoctorEleks)
APP_MIS_DB_URL=jdbc:sqlserver://db.internal:1433;databaseName=DoctorEleks;encrypt=true
APP_MIS_DB_USERNAME=<з vault>
APP_MIS_DB_PASSWORD=<з vault>

APP_DATASOURCE_PROSTH_URL=jdbc:postgresql://db.internal:5432/my_fullstack_prosth?stringtype=unspecified&sslmode=require&socketTimeout=60
APP_DATASOURCE_PROSTH_USERNAME=ictc_app
APP_DATASOURCE_PROSTH_PASSWORD=<з vault>

# --- JWT ---
# openssl rand -base64 64
APP_JWT_SECRET=<64-byte base64>
APP_JWT_EXPIRATION_MS=86400000

# --- Datasource pool (Hikari) ---
# Four module pools are built programmatically (MultiDatabaseSupport) —
# spring.datasource.hikari.* does NOT apply to them. The only supported knob:
APP_DATASOURCE_POOL_MAX=20
APP_DATASOURCE_POOL_MIN_IDLE=1
# Capacity note: the chained transaction manager still begins a transaction on
# all four module managers, but each EMF now talks to a
# LazyConnectionDataSourceProxy, so a connection is checked out only from the
# pool whose DB is actually touched (#423). Worst case (a request writing to
# every module) still reserves one connection per pool, so size max against
# concurrent transactional requests; typical single-module traffic uses 1 of 4.
# Postgres max_connections must cover 4 × APP_DATASOURCE_POOL_MAX.
# CI integration runs use APP_DATASOURCE_POOL_MAX=2.

# --- Seed-data (КРИТИЧНО: false в проді) ---
APP_SEED_DATA_ENABLED=false

# --- CORS (same-origin через nginx; allowlist — defence-in-depth) ---
# Точний allowlist, без wildcard (з credentials wildcard відображав би
# будь-який origin з jwt-cookie; wildcard тепер валить старт). Прод-значення —
# домен застосунку. WebSocket видалено (#370 item 2): нуль продюсерів/клієнтів.
APP_CORS_ALLOWED_ORIGINS=https://supercare.superhumans.com

# --- MIS (єдиний реальний клієнт; моків немає) ---
APP_MIS_API_BASE_URL=https://mis.internal/api
APP_MIS_API_TOKEN_PATH=/token
APP_MIS_API_RUN_PATH=/api/run
APP_MIS_API_LOGIN=<з vault>
APP_MIS_API_PASSWORD=<з vault>
APP_MIS_API_INSTALLATION_GUID=<з vault>

# --- LDAP / Active Directory (read-only bind; вимкнено за замовчуванням) ---
# Увімкнути тільки якщо застосунок повинен приймати корпоративні обліковки.
# Каталог використовується лише для bind/search/read; записів у AD немає.
# TLS — через системний JVM truststore; service account потребує лише прав
# на пошук і bind (без прав на запис). Значення — тільки з vault.
APP_LDAP_ENABLED=true
APP_LDAP_URLS=ldaps://ad.corp:636
APP_LDAP_BASE=dc=corp,dc=local
APP_LDAP_USERNAME=<bind-DN з vault>
APP_LDAP_PASSWORD=<з vault>

# --- CI ЗАБОРОНА (цей блок — тільки local/prod, ніколи не копіювати в CI) ---
# APP_MIS_API_* і APP_LDAP_* живуть тільки в local/prod-оточеннях. CI не
# мапить жодного MIS/LDAP-секрету: E2E працює проти tests/mis-stub
# (127.0.0.1:9099, e2e-stub credentials) з APP_LDAP_ENABLED=false
# (issues #297–#302, матриця середовищ — у AGENTS.md «Test isolation»).

# --- Mail ---
SPRING_MAIL_HOST=smtp.internal
SPRING_MAIL_PORT=587
SPRING_MAIL_USERNAME=<user>
SPRING_MAIL_PASSWORD=<pass>
SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH=true
SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE=true
# SMTP timeouts (defaults in application.yml: 5s connect / 10s read+write) —
# without them one hung send blocks the scheduler thread that also drains
# the audit outbox.
SPRING_MAIL_CONNECTIONTIMEOUT_MS=5000
SPRING_MAIL_READTIMEOUT_MS=10000
SPRING_MAIL_WRITETIMEOUT_MS=10000

# --- Brak email notification (stage 6, TP-LL-02; issues #309-#319) ---
# After a confirmed training-prosthesis brak the backend mails every user with
# role PROSTHETICS_ADMINISTRATOR. The address comes from users.email — no
# address, no mail (SKIPPED_NO_RECIPIENTS in the audit log, visible in /admin).
# Operator pre-flight (before go-live and after every admin change):
#   SELECT login, email FROM users WHERE role='PROSTHETICS_ADMINISTRATOR';
# Every returned row MUST have a non-empty email. SMTP credentials stay in
# vault (SPRING_MAIL_* above); sender address and on/off switch live in
# app.prosthetics.brak-notification (defaults: noreply@hospital.local / true).
# v2 guaranteed delivery (issue #320; sweep-only since #321 — there is no eager
# after-commit sender because it breaks under ChainedTransactionManager): every
# stage-6 brak inserts a PENDING row into prosthetics_brak_notifications (same
# transaction as the brak). A scheduled sweep
# (app.prosthetics.brak-notification.outbox-poll-ms, default 60 s) retries
# PENDING/FAILED rows up to outbox-max-attempts (default 5);
# exhausted rows go DEAD and need an operator. Inspect the queue:
#   SELECT brak_event_id, kind, status, attempts, last_error
#   FROM prosthetics_brak_notifications WHERE status <> 'SENT';
# Re-drive after fixing SMTP (the next sweep picks the row up again):
#   UPDATE prosthetics_brak_notifications
#   SET status='PENDING', attempts=0, last_error=NULL WHERE status='DEAD';
# Threshold escalation (epic #322, issues #322-#328): every brak whose order
# chain reached count >= 3 (trigger steps of stages 6 and 9 summed per
# orderId) additionally queues a THRESHOLD row (subject "Брак №N…", repeat on
# every further brak). List escalations of one order:
#   SELECT brak_event_id, status, attempts, last_error
#   FROM prosthetics_brak_notifications
#   WHERE kind='THRESHOLD' AND order_id='<order-uuid>' ORDER BY created_at;
#
# --- Brak email: sender, recipient, bounce (issue #438) ---
# SENDER. The default sender is noreply@hospital.local — a domain the SMTP
# account does not own. The mail server still accepts the message (SMTP 250),
# but SPF/DKIM/DMARC fail afterwards, so the mail can be rewritten, spam-filed
# or bounced long after the app logged the delivery. The app cannot see a
# bounce (it happens after the 250), so set an authorized sender:
#   APP_PROSTHETICS_BRAK_NOTIFICATION_FROM=<address authorized for the SMTP account>
# At startup the backend logs the effective configuration and WARNs when the
# sender domain differs from the SMTP account domain (domains only, no
# credentials):
#   Brak email notification: senderDomain=… smtpHost=… smtpPort=… smtpAccountDomain=…
#
# RECIPIENT. Recipients are the users with role PROSTHETICS_ADMINISTRATOR that
# have a non-empty users.email. The address is written ONCE — when the account
# is seeded — so changing APP_TEST_EMAIL<n> does NOT update an existing user
# (UserSeedService skips an existing login). There is no API/UI to edit the
# address; correct it in the database:
#   UPDATE users SET email='<address>'
#   WHERE role='PROSTHETICS_ADMINISTRATOR' AND (email IS NULL OR btrim(email)='');
#   SELECT login, email FROM users WHERE role='PROSTHETICS_ADMINISTRATOR';
#
# DELIVERY EVIDENCE. Every attempt writes the legacy audit row
# (BrakNotification / SENT|FAILED|SKIPPED_* in the core audit log) AND the
# canonical event prosthetics.notification.delivery.outcome (module outbox ->
# core audit_events -> Audit console). The canonical event carries
# deliveryKind (SINGLE|THRESHOLD), recipientCount, outcomeCode and attempt.
# A brak owns TWO mails by design: SINGLE (per brak) and, from the third brak
# of an order chain, THRESHOLD (subject "Брак №N…") — the log line carries the
# kind so they can be told apart.
#
# NOT A BUG (do not chase):
#   - a brak on stage 9 (d0000020/e0000032) never mails (stage 6 only);
#   - SKIPPED_NO_RECIPIENTS — no prosthetics administrator with an address;
#   - app.prosthetics.brak-notification.enabled=false — mails are switched off;
#   - the log says "accepted by SMTP", not "delivered": a 250 is not an inbox.
#
# BOUNCE. When the app logged the delivery but no mail arrived, the message
# left the system — look for a delivery report (DSN) in the mailbox of the
# SMTP account (SPRING_MAIL_USERNAME); a 550 at that point (unknown mailbox,
# policy, spam) is invisible to the application.

# --- Logging ---
LOGGING_LEVEL_ROOT=INFO
LOGGING_LEVEL_COM_SUPERHUMANS=INFO
LOGGING_LEVEL_ORG_HIBERNATE=INFO
SPRING_LIQUIBASE_LOG_LEVEL=WARN

# --- Swagger (вимкнений у prod-proфілі, але надійно) ---
SPRINGDOC_API-DOCS_ENABLED=false
SPRINGDOC_SWAGGER-UI_ENABLED=false

# --- Misc ---
SERVER_PORT=8085
SERVER_COMPRESSION_ENABLED=true
SERVER_COMPRESSION_MIME-TYPES=application/json,text/html,text/xml
```

### A.2 `.env` (docker-compose, якщо є)

```bash
# .env
COMPOSE_PROJECT_NAME=ictc
POSTGRES_VERSION=16
POSTGRES_USER=ictc_app
POSTGRES_PASSWORD=<з vault>
POSTGRES_DB_INIT=true

# БД (docker-compose створює 4)
DB_PORT=5432
JVM_XMS=1g
JVM_XMX=2g

# Frontend
VITE_API_BASE=/api
```

### A.3 `docker-compose.yml` (опційно)

```yaml
services:
  db-core:
    image: postgres:16
    environment:
      POSTGRES_USER: ictc_app
      POSTGRES_PASSWORD: ${POSTGRES_PASSWORD}
      POSTGRES_DB: my_fullstack_core
    volumes: [db-core-data:/var/lib/postgresql/data]
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U ictc_app -d my_fullstack_core"]

  # (analogously: db-icu, db-med, db-prosth)

  backend:
    build: ./backend
    environment:
      - SPRING_PROFILES_ACTIVE=prod
      - APP_DATASOURCE_CORE_URL=jdbc:postgresql://db-core:5432/my_fullstack_core
      - APP_DATASOURCE_CORE_USERNAME=ictc_app
      - APP_DATASOURCE_CORE_PASSWORD=${POSTGRES_PASSWORD}
      # ... (4 джерел)
      - APP_SEED_DATA_ENABLED=false
    depends_on:
      db-core: { condition: service_healthy }
      # ...
    restart: unless-stopped

  frontend:
    image: nginx:alpine
    volumes:
      - ./frontend/dist:/usr/share/nginx/html:ro
      - ./nginx/ictc.conf:/etc/nginx/conf.d/ictc.conf:ro
    depends_on: [backend]

volumes:
  db-core-data:
  # ...
```

---

## Appendix B — systemd unit

```ini
# /etc/systemd/system/ictc.service
[Unit]
Description=Supercare (Spring Boot)
After=network.target postgresql.service
Wants=postgresql.service

[Service]
Type=simple
User=ictc
Group=ictc

# Secrets / config — не у command line (видно в `ps`)
EnvironmentFile=/etc/environment-file-ictc

# Timezone — scheduled jobs (07:00 auto-close, 09:00 escalation) fire in the
# JVM default timezone; pin it or the hours shift on non-Kyiv hosts.
Environment=TZ=Europe/Kyiv

# JVM
ExecStart=/usr/bin/java \
  -Xms1g -Xmx2g \
  -XX:+UseG1GC \
  -XX:MaxGCPauseMillis=200 \
  -XX:+HeapDumpOnOutOfMemoryError \
  -XX:HeapDumpPath=/var/lib/ictc/logs/heapdump.hprof \
  -Djava.security.egd=/dev/urandom \
  -jar /opt/ictc/app.jar \
  --spring.profiles.active=prod

# Limits
LimitNOFILE=65536
LimitNPROC=32768

# Auto-restart (з backoff)
Restart=on-failure
RestartSec=5
StartLimitIntervalSec=60
StartLimitBurst=5

# Hardening (не «over-do»)
NoNewPrivileges=true
ProtectSystem=strict
ProtectHome=true
PrivateTmp=true
PrivateDevices=true
RestrictSUIDSGID=true
RestrictRealtime=true
LockPersonality=true
MemoryDenyWriteExecute=true
SystemCallArchitectures=native

# Logs
StandardOutput=journal
StandardError=journal
SyslogIdentifier=ictc

# Working dir (для relative paths)
WorkingDirectory=/var/lib/ictc

# Hard timeout на start
TimeoutStartSec=120
TimeoutStopSec=60

[Install]
WantedBy=multi-user.target
```

**Керування:**
```bash
sudo systemctl daemon-reload
sudo systemctl enable --now ictc
sudo systemctl status ictc
journalctl -u ictc -f
systemctl restart ictc
systemctl stop ictc
```

**Перевірка модуля «Перевірка обладнання» після розгортання**

Збирайте фронтенд і повний бекенд з одного коміту в Git. Для запуску готового JAR залиште `WorkingDirectory=/var/lib/ictc`. Git на сервері виконання не потрібен. Після перезапуску перевірте останнє рішення про доступність модуля.

```bash
journalctl -u ictc -b --no-pager | grep -F 'Equipment feature provenance:' | tail -1
```

Очікуйте `enabled=true` і `reason=OK_PACKAGED`. За `METADATA_OFF`, `ASSEMBLY_SHA_INVALID` чи `ASSEMBLY_SHA_MISMATCH` перевірте доступність Git при збірці та виконайте повну чисту збірку з кореня бекенду. За HTTP 409 на маршрутах обладнання перевірте збіг версій фронтенду і бекенду та оновіть сторінку.

Після повторного входу перевірте завантаження списку працівників у вкладці адміністратора «Доступ до обладнання» та картку модуля для лікаря з раніше наданим правом `EQUIPMENT_CHECK`.

**Health-check (systemd 240+):**
```bash
# /etc/systemd/system/ictc.service.d/override.conf
[Service]
ExecStartPost=/usr/bin/curl -fsS http://localhost:8085/api/health || true
```

---

## Appendix C — nginx reverse proxy (supercare.superhumans.com, внутрішня мережа)

> Рішення власника (epic #344, корекція 07.10.2026, P1 #346): домен доступний лише з LAN/VPN
> (публічного DNS нема — NXDOMAIN зовні), але сертифікат — публічний **Let's Encrypt**
> (ECDSA, діє до 05.01.2027): випуск/поновлення — **DNS-01 через Cloudflare API**,
> `certbot.timer` увімкнено, не вимикати і не видаляти `certbot`. Cloudflare Origin
> для прямого використання **відхилено** (клієнти давали `ERR_CERT_AUTHORITY_INVALID`,
> встановлення кореня заборонено; правильна Cloudflare-схема з публічним DNS несумісна
> з «тільки LAN») — його файли лишаються в `/etc/nginx/tls/supercare/` лише як резерв,
> nginx їх не використовує. Вбудований SSL застосунку вимкнено (P0 #345); backend завжди
> plain HTTP на `127.0.0.1:8085`, `server.forward-headers-strategy: framework`.
> Credentials Cloudflare API живуть тільки на прод-хості — ніколи в репо.

```nginx
# /etc/nginx/conf.d/ictc.conf
# Protect the backend and bound unauthenticated mutation/audit traffic by the
# socket peer (not client-supplied X-Forwarded-For). Tune against production
# traffic before raising the limits.
limit_req_zone $binary_remote_addr zone=ictc_api:10m rate=20r/s;
limit_req_status 429;

upstream ictc_backend {
    server 127.0.0.1:8085;
    # Keep exactly one application instance: token revocations are in-memory
    # and are not shared across JVMs (#371). Do not add another server here
    # until a shared revocation store is implemented and verified.
    keepalive 32;
}

server {
    listen 80;
    server_name supercare.superhumans.com;
    # Тримати відкритим лише якщо це дозволено політикою мережі; інакше порт 80 закритий.
    return 301 https://$server_name$request_uri;
}

server {
    listen 443 ssl http2;
    server_name supercare.superhumans.com;

    # TLS — Let's Encrypt, DNS-01 (P1 #346, корекція 07.10.2026).
    # Стандартний layout certbot; фактичні шляхи звірити на хості
    # (`certbot certificates`). Після кожної ротації — `nginx -t` + reload.
    ssl_certificate     /etc/letsencrypt/live/supercare.superhumans.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/supercare.superhumans.com/privkey.pem;
    ssl_protocols       TLSv1.2 TLSv1.3;
    ssl_ciphers         HIGH:!aNULL:!MD5;
    ssl_session_cache   shared:SSL:10m;
    ssl_session_timeout 10m;

    # Headers
    add_header Strict-Transport-Security "max-age=63072000; includeSubDomains" always;
    add_header X-Content-Type-Options nosniff;
    add_header X-Frame-Options DENY;
    add_header Referrer-Policy strict-origin-when-cross-origin;

    # Frontend (статика)
    location / {
        root /var/www/ictc;
        try_files $uri $uri/ /index.html;
        index index.html;
        expires 1y;
        add_header Cache-Control "public, immutable";
    }

    # API
    location /api/ {
        limit_req zone=ictc_api burst=60 nodelay;
        proxy_pass http://ictc_backend;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        # #361: OVERWRITE, never append. $proxy_add_x_forwarded_for keeps any
        # client-supplied XFF entries AHEAD of the real IP, and the framework
        # strategy takes the first value - so appending let a client spoof the
        # login-lockout key and the audit IP. $remote_addr is the socket peer
        # nginx actually saw: the single trusted source for the client IP.
        proxy_set_header X-Forwarded-For $remote_addr;   # ← КРИТИЧНО для lockout + AuditLog.ipAddress (#361)
        proxy_set_header X-Forwarded-Proto $scheme;                    # ← КРИТИЧНО для Secure jwt cookie (P0 #345)
        proxy_set_header X-Forwarded-Host $host;
        proxy_read_timeout 300s;
        proxy_send_timeout 300s;
        client_max_body_size 20m;   # evidence files (10 MB) + PDF
    }

    # Swagger — вимкнений у prod, але на всяк випадок
    location ~ ^/(swagger-ui|api-docs) {
        return 404;
    }

}
```

> **Сесійні припущення (#371 item 3):** (a) токен-ревокації живуть у пам'яті одного JVM — рестарт їх стирає. Production nginx має рівно один backend instance; не додавайте другий upstream, доки revocation store не стане спільним для інстансів. Записи видаляються при replay (lazy eviction), тому map може зростати до рестарту; контролюйте її розмір/перезапуски. (b) `Secure`-кука, видана по HTTPS, не стирається HTTP-запитом через mismatch прапорців — logout виконуйте тільки через HTTPS.

### LOCAL password rotation (#371 item 7)

Password changes are currently an operator/DBA procedure; no self-service endpoint exists. Generate a BCrypt hash using the approved offline BCrypt utility (never pass the plaintext password as a process argument or put it in SQL/history), then connect to the core database over the approved admin path and bind the login/hash parameters in the approved database client:

```sql
BEGIN;
UPDATE users
SET password_hash = $2, updated_at = now()
WHERE login = $1
  AND auth_provider = 'LOCAL'
  AND deleted IS NOT TRUE
RETURNING id, login;
-- Execute as a prepared statement with bound parameters:
--   $1 = login, $2 = BCrypt hash
-- Verify exactly one row is returned, then COMMIT; otherwise ROLLBACK.
COMMIT;
```

Do not update LDAP rows or store plaintext. Record the operator, ticket, account identifier, and timestamp in the approved operational audit trail; never record the password or hash in tickets/logs. Rotation does not invalidate already-issued JWTs: allow their configured TTL to expire, or use the established account-disable procedure if immediate access revocation is required.

**Перевірка (з LAN-машини):**
```bash
nginx -t
sudo systemctl reload nginx
curl -I https://supercare.superhumans.com/api/patients
openssl s_client -connect supercare.superhumans.com:443 -showcerts  # ланцюжок Cloudflare Origin
```

---

## Appendix D — Щоденний backup job

### D.1 `pg_dump` скрипт

```bash
#!/usr/bin/env bash
# /usr/local/bin/ictc-backup.sh
set -euo pipefail

LOG=/var/log/ictc-backup.log
BAK_LOCAL=/var/lib/ictc/backups
BAK_REMOTE=nas:  # rsync destination
BAK_S3=ictc-prod  # rclone remote

TS=$(date +%Y%m%d-%H%M%S)
DBS=(my_fullstack_core my_fullstack_icu my_fullstack_med my_fullstack_prosth)

mkdir -p "${BAK_LOCAL}"

log() { echo "[$(date -Is)] $*" | tee -a "${LOG}"; }

log "=== Starting backup ${TS} ==="

for db in "${DBS[@]}"; do
  f="${BAK_LOCAL}/${db}_${TS}.dump"
  if ! pg_dump -Fc --no-owner --no-privileges "$db" > "$f" 2>> "${LOG}"; then
    log "ERROR: pg_dump failed for ${db}"
    exit 1
  fi
  log "OK: ${db} → ${f} ($(du -h "$f" | cut -f1))"
done

# Ротація: 7 щоденних
for db in "${DBS[@]}"; do
  ls -1t "${BAK_LOCAL}/${db}_"*.dump 2>/dev/null | tail -n +8 | xargs -r rm -f
done

# → NAS (rsync)
rsync -a --delete "${BAK_LOCAL}/" "nas:/backups/ictc/" 2>> "${LOG}" \
  && log "OK: rsync → NAS" \
  || { log "ERROR: rsync failed"; exit 1; }

# → S3 (rclone)
rclone copy "${BAK_LOCAL}" "${BAK_S3}/daily" --transfers 4 2>> "${LOG}" \
  && log "OK: rclone → S3" \
  || { log "ERROR: rclone failed"; exit 1; }

# Перевірка інтегритети (тилового) — на останньому
LAST=$(ls -1t "${BAK_LOCAL}/${DBS[0]}"_*.dump | head -1)
pg_restore --list "$LAST" > /dev/null 2>&1 \
  && log "OK: integrity check passed" \
  || { log "ERROR: dump corrupt"; exit 1; }

log "=== Backup complete ${TS} ==="
```

### D.2 `systemd timer`

```ini
# /etc/systemd/system/ictc-backup.service
[Unit]
Description=Supercare Daily Backup

[Service]
Type=oneshot
User=ictc
ExecStart=/usr/local/bin/ictc-backup.sh
```

```ini
# /etc/systemd/system/ictc-backup.timer
[Unit]
Description=Run ICU backup daily at 02:00

[Timer]
OnCalendar=*-*-* 02:00:00
Persistent=true

[Install]
WantedBy=timers.target
```

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now ictc-backup.timer
systemctl list-timers ictc-backup.timer
```

### D.3 `pgBackRest` (для PITR — рекомендовано)

```ini
# /etc/pgbackrest.conf
[ictc-prod]
pg1-path = /var/lib/postgresql/16/main
pg1-port = 5432
repo1-path = /var/lib/pgbackrest
repo1-retention-full = 4
repo1-retention-diff = 14
repo1-retention-arch = 1
archive-timestamp = y
process-max = 4
```

```xml
<!-- PostgreSQL 16 postgresql.conf -->
wal_level = replica
archive_mode = on
archive_command = 'pgbackrest archive-push %p'
```

**Щоденний full + щогодинний diff:**
```bash
pgbackrest --stanza=ictc-prod backup --type=full
pgbackrest --stanza=ictc-prod backup --type=diff   # щогодини через cron
pgbackrest --stanza=ictc-prod verify                # щонеділі
```

**Restore:**
```bash
pgbackrest --stanza=ictc-prod restore \
  --type=time --target="2026-08-20 12:34:00+03" \
  --target-tie=latest
```

---

## Appendix E — Rollback runbook

### E.1 Коли rollback?

- ❌ Liquibase changeset **зламав** старт (`ChecksumMismatchException`, `SQLSyntaxError`).
- ❌ Бізнес-логіка «поїхала» (наприклад, `UPDATE` без `WHERE` через одрук).
- ❌ Регресія в коді (новий JAR).
- ❌ Performance regression (новий changeset додати slow-запити).
- ✅ Не rollback: ліцензійні питання, security-patch (виправте forward).

### E.2 Кроки (покроково)

```bash
# 0. ОЦІНИ: що саме пішло не так? (див. 5.x FAQ)
#    - Код? (→ E.2, E.3)
#    - Data? (→ E.3, E.4)
#    - Обидва? (→ E.4)

# ========================================================================
# E.2. CODE ROLLBACK (дані не пошкоджені)
# ========================================================================
systemctl stop ictc

# Старий JAR має бути на диску (версія v1.x.y-1)
ls -la /opt/ictc/releases/
#   icu-1.10.0.jar
#   icu-1.10.1.jar   ← поточний (зламаний)
#   icu-1.9.9.jar    ← останній відомий «good»
#
# Якщо є «last good» — просто поверніть:
ln -sfn /opt/ictc/releases/ictc-1.9.9.jar /opt/ictc/app.jar

systemctl start ictc
journalctl -u ictc -f
# Перевірити health + 3-5 бізнес-флу

# ========================================================================
# E.3. DATA ROLLBACK (дані пошкоджені, код неважливий)
# ========================================================================
systemctl stop ictc

# Знайти останній «good» dump
ls -la /backup/pre-deploy-*-my_fullstack_*.dump
#   pre-deploy-20260820-090000-my_fullstack_core.dump   ← перед деплоєм
#   pre-deploy-20260820-090000-my_fullstack_icu.dump
#   pre-deploy-20260820-090000-my_fullstack_med.dump
#   pre-deploy-20260820-090000-my_fullstack_prosth.dump

# Перевірити інтегритет
for f in /backup/pre-deploy-20260820-090000-*.dump; do
  pg_restore --list "$f" > /dev/null && echo "OK: $f"
done

# Відновити (POSSIBLE: це НЕ атомарно для 4 БД — тримайте в mind)
for db in my_fullstack_core my_fullstack_icu my_fullstack_med my_fullstack_prosth; do
  psql -d postgres -c "DROP DATABASE IF EXISTS ${db};"
  createdb -O ictc_app "${db}"
  pg_restore --clean --if-exists --no-owner --no-privileges \
    -d "${db}" "/backup/pre-deploy-20260820-090000-${db}.dump"
done

# ========================================================================
# E.4. CODE + DATA ROLLBACK (обидва)
# ========================================================================
# = E.2 + E.3 в одному порядку:
systemctl stop ictc
# → E.3 (data)
# → E.2 (code: ln -sfn last-good-jar)
systemctl start ictc
```

### E.3 Часті помилки при rollback

| Помилка | Наслідок | Фікс |
|---|---|---|
| `pg_restore -c` на «займаний» БД | `ERROR: database is being accessed by other users` | `systemctl stop ictc` + `pg_terminate_backend` |
| Втрачений `--clean --if-exists` | `ERROR: table already exists` | Додайте `--clean --if-exists` |
| `pg_restore` без `--no-owner` | `ERROR: must be owner` | `--no-owner --no-privileges` |
| Забули відновити `DATABASECHANGELOG` | Старий changeset «застосований» →ChecksumMismatch на старті | **Не забувайте** — `DATABASECHANGELOG` теж у dump |
| `pg_restore` 4 БД по черзі | Між БД — застосунок «не бачить» повну картину | Зупинити застосунок, відновити, запускати |
| Rollback у «робочий час» | Пацієнти / лікарі чують downtime | Планувати на low-traffic (ноч/вечір) |

### E.4 Перевірка після rollback

```bash
# 1. Health
curl -fsS https://domain/api/health
# 2. Бізнес-флу (5-10 хвилин)
# 3. Перевірити, що DATABASECHANGELOG «чистий» від зламаних changeset-ів
for db in my_fullstack_core my_fullstack_icu my_fullstack_med my_fullstack_prosth; do
  psql -d "$db" -c "SELECT id, author, filename, dateexecuted FROM DATABASECHANGELOG ORDER BY dateexecuted DESC LIMIT 5;"
done
# 4. Аудит — хтось «бачив» помилку?
psql -d my_fullstack_core -c "SELECT * FROM audit_logs WHERE action LIKE '%ERROR%' ORDER BY timestamp DESC LIMIT 10;"
```

### E.5 Forward-fix (замість rollback)

Якщо rollback **неможливий** (наприклад, дані вже «записані» в новий формат), **forward-fix** — новий changeset, який «скасовує» зміну:

```sql
--liquibase formatted sql
--changeset split-core:7
--comment Revert split-core:6 (group_code was a mistake)
ALTER TABLE permissions DROP COLUMN IF EXISTS group_code;
--rollback ALTER TABLE permissions ADD COLUMN IF NOT EXISTS group_code VARCHAR(64);
```

### E.6 Rollback, що звужує колонку — два відомі винятки

`ALTER COLUMN … TYPE VARCHAR(N)` з меншим `N` у rollback **обрізає або падає**, якщо в таблиці
вже є довші значення. Правило для всіх нових changeset-ів: спочатку перевірка довжини
(`IF EXISTS (SELECT 1 … WHERE length(col) > N) THEN RAISE EXCEPTION … END`), потім сам `ALTER`.
Це перевіряє `LiquibaseRollbackGuardTripwireTest`.

Два застосовані changeset-и порушують правило і **заморожені** checksum-ом (`DATABASECHANGELOG`
у кожному середовищі; редагування файлу дає «Validation Failed» на старті — перевірено, що
`--validCheckSum` не врятує):

| Changeset | Колонка | Небезпека | Що робити перед rollback |
|---|---|---|---|
| `core/004` (`split-core:4`) | `audit_logs.entity` 255 → 100 | обрізає реальні URI виду `/instances/{uuid}/steps/{uuid}/complete` | перевірити `SELECT max(length(entity)) FROM audit_logs;`, при >100 — спочатку архівувати/чистити |
| `prosth/007` (`split-prosth:21`) | `prosthetics_flow_instances.pause_category` 32 → 16 | forward-чистка (`:22`) NULL-ить лише 3 відомі значення; вільний текст, записаний пізніше, буде обрізано | перевірити `SELECT pause_category, length(pause_category) … GROUP BY 1` і вирішити долю даних |

Це «правильно» з точки зору лічильника: 1 → 2 → 3 → … → 6 (зламано) → **7 (скасовує 6)** → 8 → …

---

## Зв'язок з AGENTS.md

Цей runbook **доповнює** AGENTS.md, а не замінює його:
- AGENTS.md — **як розробляти** (локальний цикл, CI, тести).
- Цей runbook — **як експлуатувати** (продакшн, БД, безпека).

Якщо є конфлікт — AGENTS.md має пріоритет для коду, цей runbook — для эксплуатации.

## Зв'язок з ТЗ

- §30 (SOFA inputs) — див. AGENTS.md «2026-07-31».
- §46-§53 ( clinical validation) — див. AGENTS.md «Compliance Fixes».
- §79-§81 (audit, IP, soft-delete) — див. AGENTS.md.
- §94, §98 (PDF transfer, MIS audit) — див. AGENTS.md.

## Зв'язок з CI

CI pipeline (`.github/workflows/playwright.yml`) — **не** деплоює. Це **лише** CI (6 джобів: format-check, backend-test, backend-integration, frontend-test, e2e-test, build). Для продакшну потрібен **окремий** pipeline (GitHub Actions / GitLab CI / self-hosted), який:
1. Збірає JAR + dist (як `build` джоб).
2. Деплоює (через systemd / docker / k8s).
3. Health-check.
4. Smoke-тести.
5. Алерт (Telegram / email / PagerDuty).

Див. AGENTS.md «Repeatable CI Development Workflow (THE Loop)» — це **dev-loop**, не deployment.

## Додаткові ресурси

- [Liquibase docs](https://docs.liquibase.com/) — changeset, checksum, rollback
- [PostgreSQL docs: pg_dump](https://www.postgresql.org/docs/16/app-pgdump.html)
- [PostgreSQL docs: PITR](https://www.postgresql.org/docs/16/continuous-archiving.html)
- [Spring Boot externalized config](https://docs.spring.io/spring-boot/docs/current/reference/html/externalized-configuration.html)
- [systemd service](https://www.freedesktop.org/software/systemd/man/systemd.service.html)
- [nginx reverse proxy](https://docs.nginx.com/nginx/admin-guide/web-server/reverse-proxy/)

---

## Appendix F — Audit v2: експлуатація (epic #329, фаза F8 #338)

Канонічне сховище: `audit_events` + `audit_event_targets` (+ `audit_legacy_events`
після backfill) у `my_fullstack_core`. Транспортні копії — `audit_outbox` у кожній
модульній БД: `my_fullstack_icu`, `my_fullstack_med`, `my_fullstack_prosth` і
`my_fullstack_handover` (остання існує та релеїться лише за `APP_HANDOVER_ENABLED=true`;
вимкнений модуль не вимагає п'ятої БД). Холодний архів: `audit_events_archive`, `audit_event_targets_archive`,
`audit_legacy_events_archive` (тільки append, консоль їх не читає).

Handover-події (`handover.*`) записуються в outbox тієї самої handover-транзакції, що й
бізнес-факт: **локальний** збій запису відкочує команду (`fail-closed`), а збій **доставки**
після commit лише лишає рядок у черзі (`PENDING`/retry) і не блокує клінічні команди.
Доставка ідемпотентна за `audit_id` + hash payload; повторний relay не створює дубля в
`audit_events`. Історичні handover-події в core читаються консоллю незалежно від поточного
стану `APP_HANDOVER_ENABLED`.

### F.1 Cutover: dual-write → тільки v2 (порядок дій)

1. Деплой релізу з F8: застосунок пише ОБИДВА світи (v2 події + legacy `audit_logs`).
2. У low-traffic вікно: `POST /api/admin/audit/backfill` (ADMINISTRATOR).
   Очікувано: `verified: true`, `checksumMismatches: []`.
   Якщо `verified: false` — дивитись `checksumMismatches` (до 100 записів), НЕ йти далі.
   Орієнтовна тривалість: `rows / 171` сек (виміряно F8.7) + ~1 SELECT/рядок
   на verify-прохід; блокуючий HTTP-запит тримає весь цикл — планувати вікно.
3. Повторити backfill (ідемпотентно) до `inserted: 0` + `verified: true`.
   (Окремої read-only верифікації нема і не треба (#397 item 7):
   повторний прогін ідемпотентного backfill IS the verification.)
4. Перемкнути консоль: основна — «Події (Audit v2)» (`/api/audit/events`);
   legacy-таблиця лишається для звірки на період сумісності.
5. Зупинити legacy-записи: `APP_AUDIT_LEGACY_WRITE_ENABLED=false` (env, рестарт).
   Властивість: `app.audit.legacy-write-enabled` (default `true`).
   Відкат: повернути `true` — нові legacy-рядки знову пишуться, backfill їх підбере.
5a. **Фінальний backfill ПІСЛЯ фліпу (КРИТИЧНО, AC#1 #394):** покриває рядки,
    записані між останнім pre-flip backfill (крок 2-3) та фліпом (крок 5).
    Без цього кроку майбутній `DROP TABLE audit_logs` (E3, пізніше окремим PR)
    втратить історію вікна фліпу. Повторювати до `inserted: 0 && verified: true`
    і записати evidence (звіт + кількість рядків) в issue #394.
6. Історію при rollout НЕ видаляти (`audit_logs` лишається недоторканим)
   до виконання кроку 5a + окремого рішення про дроп (E3).

### F.2 Least-privilege ролі (застосувати DBA до cutover)

Застосунок працює з привілейованою роллю; кодовий захист — `@Immutable` сутності,
delete-blocking репозиторії (доведено `AuditAppendOnlyIntegrationTest`), Liquibase
`core/012` (`REVOKE UPDATE, DELETE ... FROM PUBLIC`). Для prod-ролей додати:

```sql
-- Виконувати роллю-власником БД. ICTC_APP замінити на реальну роль застосунку.
REVOKE UPDATE, DELETE ON audit_events, audit_event_targets, audit_legacy_events FROM ICTC_APP;
REVOKE UPDATE, DELETE ON audit_events_archive, audit_event_targets_archive,
    audit_legacy_events_archive FROM ICTC_APP;
-- Модульні outbox-таблиці relay ОНОВЛЮЄ за дизайном (claim/lease/retry/delivered):
-- їх НЕ чіпати. Перевірити в кожній модульній БД:
--   my_fullstack_icu, my_fullstack_med, my_fullstack_prosth: audit_outbox — без REVOKE.
--   my_fullstack_handover: audit_outbox — без REVOKE (лише якщо APP_HANDOVER_ENABLED=true).

-- Read-only роль для розслідувань (SELECT-only, без права бачити medicale деталі
-- поза ALLOWLIST — точні клінічні значення віддає тільки AUDIT_SECURITY_ACCESS/AUDITOR):
CREATE ROLE audit_reader NOLOGIN;
GRANT CONNECT ON DATABASE my_fullstack_core TO audit_reader;
GRANT USAGE ON SCHEMA public TO audit_reader;
GRANT SELECT ON audit_events, audit_event_targets, audit_legacy_events,
    audit_events_archive, audit_event_targets_archive, audit_legacy_events_archive
    TO audit_reader;
```

Перевірка: під `ictc_app` виконати `UPDATE audit_events SET outcome='X' WHERE ...`
→ має бути відхилено (`ERROR: permission denied`).

### F.3 Backfill (§H.4): правила експлуатації

- Запускати в low-traffic вікно: під час прогону legacy-райтери працюють (dual-write),
  рядки, закомічені після снепшота, підбере наступний прогін (verify рахує тільки снепшот).
- `API_*` → `legacy.http.request`, решта ручних → `legacy.audit.action`; `outcome`
  завжди `UNKNOWN_LEGACY`, `schema_version: 0`, `contextCompleteness: LEGACY`.
- Naive `timestamp` мігрує як UTC-assumed з прапорцем `LEGACY_NAIVE`: точний
  server-local offset невідомий — запити за legacy-період несуть похибку ±offset.
  Нові події — завжди `Instant` UTC.
- Нічого не реконструюється: відсутні old/new лишаються `null`; legacy-запис
  ніколи не подається як доказ успішної операції (бейдж у консолі).

### F.3.1 Перехідний режим таблиці `audit_logs` (після F.1)

- `audit_logs` — **legacy-джерело для одноразового backfill, а не джерело істини**.
  Клієнти консолі читають лише `audit_events` / `audit_legacy_events`; запити до
  `GET /api/audit` лишаються legacy-сумісними, але нові події туди не пишуться
  після `APP_AUDIT_LEGACY_WRITE_ENABLED=false`.
- Жодного запиту не робиться «останнім рядком» (`saveNextEntry`) — сканування
  keyset-сторінками по `id > cursor` (`ORDER BY id LIMIT 1000`), тож паралельні
  вставки не зміщують курсор і не пропускають рядки (#406).
- Сканування робиться батчами: існуючі рядки читаються одним
  `findBySourceTableAndSourceIds`, записується лише відсутнє, потім кожна
  сторінка перевіряється щедрим read-back (missing / checksum-drift → `verified=false`).
- Повторний прогін безпечний (`UNIQUE(source_table, source_id)` + чанкові
  коміти): рядки, що з'явилися після попереднього снепшота, підбираються наступним.
- Ad-hoc SQL по `audit_logs` після cutover не є доказом: звірятися з консоллю
  (канонічні події) та звітом backfill (`missing`/`checksumMismatches`).

### F.4 Retention (D1: тимчасові 2 роки) та архів

- `retention_until` рахується автоматично (`occurredAt + 2 роки`) для нових і backfill-рядків.
- Архіватор вимкнений за замовчуванням. Увімкнення:
  `APP_AUDIT_RETENTION_ENABLED=true` (+ опційно `APP_AUDIT_RETENTION_CRON`, default `0 0 3 * * *`,
  `APP_AUDIT_RETENTION_OUTBOX_DELIVERED_DAYS`, default `30`, `APP_AUDIT_RETENTION_CHUNK_SIZE`, default `500`).
  Властивості: `app.audit.retention.enabled/cron/outbox-delivered-days`.
- Цикл: expired `audit_events` (+ їх targets) і `audit_legacy_events` → archive-таблиці,
  потім DELETE оригіналів (targets першими — живий FK `RESTRICT`); DELIVERED outbox-копії
  старші за N днів видаляються; DEAD лишаються для розбору. Retention обходить **усі
  зареєстровані** store-и, тож handover-outbox чиститься без окремого налаштування (але
  лише коли `APP_HANDOVER_ENABLED=true` — вимкнений модуль не створює store).
- Ручний запуск: `POST /api/admin/audit/retention/run` (ADMINISTRATOR) → звіт
  `{archivedEvents, archivedTargets, archivedLegacy, deletedOutboxByModule}`.
- Backup: щоденний `pg_dump -Fc` (Appendix D) покриває і archive-таблиці
  (та ж БД `my_fullstack_core`); PITR через pgBackRest — без змін.

### F.5 Моніторинг і алерти (механізм D6: Actuator)

Ендпоінти (та ж автентифікація, що й API): `/actuator/health`, `/actuator/info`,
`/actuator/metrics` (JSON; Prometheus scrape-формат потребує
`micrometer-registry-prometheus` — не вендорено, див. нижче).
Ключові метрики (`module` = platform/icu/medication/prosthetics/handover/legacy):

| Метрика | Тип | Поріг алерту (пропозиція) | Дія |
|---|---|---|---|
| `audit.outbox.backlog{module}` | gauge | `> 1000` понад 10 хв | Перевірити relay-лог, БД модуля, `audit.outbox.events.dead` |
| `audit.outbox.oldest_pending_age_seconds{module}` | gauge | `> 900` | Relay stall: `markDead`/retry-ланцюг, місце на диску, конекти |
| `audit.outbox.events.dead{module}` | counter, rate | `> 0` за 5 хв | Розбір `last_error_code` в outbox; identity/hash-конфлікти = інцидент цілісності. Ручний requeue після усунення причини (#397 item 3, endpoint нема — тільки SQL): `UPDATE audit_outbox SET relay_status='PENDING', next_attempt_at=CURRENT_TIMESTAMP, lease_until=NULL, relay_attempts=0 WHERE audit_id=? AND relay_status='DEAD';` |
| `audit.integrity.failures{module}` | counter, rate | `> 0` | Інцидент: звірити payload/outbox/canonical sha256 вручну |
| `audit.events.failed{module,reason}` | counter, rate | `> 0` за 5 хв | Емісія падає (fail-safe гасить) — дивитись `reason` + лог `Domain audit emission failed` |
| `audit.events.duplicate{module}` | counter, rate | сплеск | Норма для at-least-once (retry); сплеск = перевірити relay-таймінги |
| `audit.query.duration{operation}` | timer p95 | search `> 2s`, detail `> 1s` | Індекси `audit_events`/`targets` (`\di+`), обсяг таблиць, `EXPLAIN` |
| `audit.retention.archived.events` / `audit.retention.archived.targets` / `audit.retention.archived.legacy` | counter | `== 0` 7 днів при увімкненому retention | Архіватор не спрацьовує (cron/флаг) |
| `audit.backfill.rows` | counter | — | Інформаційна (backfill-прогони) |
| `audit.events.skipped{module,reason}` | counter, rate | `> 0` стійко | ЄДИНИЙ сигнал тихого de-audit: read-only-транзакція гасить емісію — розслідувати, який шлях пише в read-only (#397) |
| `audit.outbox.poll.failure{module}` | counter, rate | `> 0` за 5 хв | Relay не може прочитати outbox (конекти/схема) — дивитись лог relay |
| `audit.events.emitted{module}` / `audit.events.stored` / `audit.outbox.events.delivered` / `audit.outbox.events.retry` | counter | — | Інформаційні: потік подій emit→store→deliver; retry — норма для at-least-once |
| `audit.relay.delivery.duration{module}` | timer p95 | `> 30s` | Повільна доставка (БД/мережа між модулем і core) |
| `audit.retention.outbox.deleted{module}` | counter | сплеск | Масове чищення DELIVERED — звірити з cron-розкладом retention |

Обсяг сховища: `SELECT pg_total_relation_size('audit_events')` (і `_archive`,
`audit_legacy_events`, `audit_outbox` у кожній БД) — у щотижневий чек.
Покриття (хто що не пише): `audit.events.emitted{module}` ≈ 0 при живому трафіку
модуля = зламаний emit-шлях.

Prometheus: для scrape-формату додати `micrometer-registry-prometheus`
(потребує доступу до Maven Central на збірці) — тоді `/actuator/prometheus`.

### F.6 Restore-drill для аудиту (щоквартально)

1. На staging відновити `my_fullstack_core` з dump (Appendix D/E).
2. Перевірити: `SELECT COUNT(*) FROM audit_events_archive` збігається з prod;
   `GET /api/audit/events/{auditId}` для 3 випадкових подій → `integrityVerified: true`.
3. Вибірково: перерахувати sha256 payload вручну проти `integrity_hash`.
4. Зафіксувати результат (дата, хто, OK/FAIL) — Issue/Confluence.

### F.7 Виміряні орієнтири (§B7, локальний стенд, scratch-БД)

`AuditLoadPerfIntegrationTest` (`-Daudit.local.perf=true`, у CI — SKIP):

| Операція | Обсяг | Виміряно | Регресійний поріг у тесті |
|---|---|---|---|
| Canonical write (батч, одна транзакція) | 10 000 подій | ~358 rows/s (~28 c) | `> 50 rows/s` |
| Пошук з фільтром (10 000 збігів) | стор. 20 | ~72 мс | `< 5 c` |
| Картка події + цілісність | 1 подія | ~48 мс | `< 2 c` |
| Backfill (3 legacy-рядки → копія+verify) | 5 000 рядків | ~171 rows/s (~29 c), verified | `> 20 rows/s`, verified |
| Relay drain (claim→deliver→mark) | 500 подій | ~133 events/s (~4 c), dead-delta 0 | `> 5 events/s`, dead-delta 0 |

Target на затвердження власником: пошук p95 < 2 c / картка < 1 c при 100k подій;
relay drain ≥ 50 events/s; backfill ≥ 100 rows/s. Пороги у тесті свідомо мʼякші
(залізо CI/ноутбуків різне) — жорсткі SLO виставляти в алертах (F.5), не в тестах.

### F.8 Що свідомо НЕ входить у код (рішення власника/середовище)

- Незмінне WORM-сховище поза БД (S3 Object Lock тощо) для архівних батчів —
  операційне рішення; зараз архів = append-таблиці + щоденний dump + PITR.
- Окрема архівна роль БД з правом тільки INSERT/SELECT в archive-таблиці —
  створити DBA за зразком F.2.
- Prometheus/Grafana/Alertmanager інстанси та пейджинг — за таблицею F.5.

### F.9 Транзакції між 4 БД — чому це не 2PC (#375)

Усі `@Transactional` за замовчуванням ідуть через `ChainedTransactionManager`:
ноги відкриваються `core → icu → med → prosth`, комітяться у зворотному порядку.

| Ситуація | Результат |
|---|---|
| Виняток у тілі методу | Відкат усіх ніг — стан консистентний |
| Збій **під час коміту** пізнішої ноги | Раніше закомічені ноги лишаються **дurable** |

Саме другий рядок — вікно, про яке йдеться в #375, і він уже траплявся в практиці
(«mixed outcome», #321). Сценарій, зафіксований тестом
`ChainedTransactionCommitWindowTest`: коміт `med` успішний, коміт `icu` падає →
бізнес-рядки в `med`/`prosth` збережені, а `audit_logs` у `core` відкочено →
**бізнес-запис без свого аудиту**.

**Чому залишили deprecated-менеджер.** Повноцінне рішення — 2PC (JTA/Atomikos), що
є непропорційним для цього розгортання. Залишковий ризик прийнято; Javadoc у
`MultiTransactionConfig` описує його разом із пасткою нижче.

**Як звузити вікно (без зміни коду).** Legacy-аудит пишеться в `core`, тоді як
бізнес-дані лежать у БД фічі. `AuditService` — єдина точка запису, тому один
перемикач прибирає core-ногу з усіх кросс-ДБ записів:

```bash
APP_AUDIT_LEGACY_WRITE_ENABLED=false
```

Це зменшує вікно до справжніх кросс-ДБ бізнес-записів. **Перед вимкненням**
переконайтеся, що аудит v2 (`audit_events` + outbox) уже працює — legacy-таблиця
стане неповною.

**Пастка: не «лікуйте» аудит через `REQUIRES_NEW`.**
`MultiTransactionStatus.registerTransactionManager` передає `TransactionDefinition`
в кожну ногу, тому `REQUIRES_NEW` призупинив би 4 відкриті ноги і відкрив 4 нові —
8 з'єднань з пулу на один запис аудиту (CI обмежує кожен пул до 2). Перевірено
розбіром байткоду.

**Інвентаризація.** `CrossDatabaseWriteInventoryTest` тримає список усіх сервісів
фіч-модулів, що пишуть бізнес-дані + core-аудит в одній транзакції (21 сервіс).
Новий такий виклик зупиняє збірку, поки його не додано до списку.

---

*Кінець документа.*
