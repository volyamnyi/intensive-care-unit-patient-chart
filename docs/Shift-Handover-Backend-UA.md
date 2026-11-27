# Передача чергування — початок backend #479

27.11.2026. **Часткова реалізація, не готова функціональність підтвердження.**

## Реалізовано

- Maven-модуль `backend/shift-handover`, включений у reactor та залежності app.
  Domain і opt-in JDBC-конфігурація без API або залежностей інших features.
- `DailyShift`: 08:00 → 08:00 наступної локальної дати, `Europe/Kyiv`;
  half-open інтервал, визначення зміни за instant, попередня звітна зміна.
  DST не підміняється фіксованими 24 годинами.
- `AdministrativeConfirmationPolicy`: явний персональний дозвіл на відділення,
  перевірка особи, ролі, scope, відкликання та чинності на серверний instant.
  HEAD_OF_DEPARTMENT додатково обмежений своїм відділенням.
  Обрано fail-closed форму grant з явним строком дії: UI/операційний порядок
  його надання та конкретні строки ще не реалізовано й не погоджено.
- `AdministrativeConfirmation`: незмінні дані однієї сторони/редакції,
  справжній actor/role, заміщуваний лікар, причина (1–500 після trim), час.
  Одна особа може бути виконавцем обох окремих адміністративних підтверджень.

## Межі

Ці класи **не здійснюють підтвердження** і не є security endpoint:
створення evidence record не доводить перевірку policy чи транзакції.
Grant повинен читатися лише з довіреного серверного сховища, а не request body.
Рольова permission matrix не використовується як персональний grant.
Немає створеної/підключеної handover PostgreSQL БД, HTTP, справжніх підписів, confirmation audit-outbox,
idempotency store, source recheck чи робочого UI.
Чинні ICU/MED/PROSTH datasources і production не змінені.

## Перевірки

- `mvn -pl shift-handover -am verify`: **9 tests, 0 failures/errors**,
  JaCoCo floor виконано.
- `mvn -pl shift-handover -am checkstyle:check -q`: успішно.
- `mvn -pl app -am compile -q`: весь app reactor компілюється.
- Без CI/push/deploy; frontend не змінювався.

## Наступний етап

Реальний PostgreSQL-прогін нового opt-in datasource/changelog, membership/
assignments, aggregate/revision/confirmation, idempotency та обов'язковий audit
в одній локальній транзакції. До відкриття confirmation API потрібні негативні
інтеграційні тести rollback при audit failure, grant revocation/version race,
власний review для адміністративного прийняття та source freshness policy.
Жодних автоматичних production grants або вгадування mapping відділень.

## Продовження: opt-in JDBC і персональні дозволи

Основа domain закомічена як `0925211b`.

- `app.handover.enabled` за замовчуванням відсутній/false: немає нового pool,
  transaction manager, міграції чи grant service.
- Явне увімкнення потребує налаштувань `app.handover.datasource.jdbc-url`,
  `username`, `password` (env-імена: `APP_HANDOVER_DATASOURCE_JDBC_URL`,
  `APP_HANDOVER_DATASOURCE_USERNAME`, `APP_HANDOVER_DATASOURCE_PASSWORD`;
  прапорець `APP_HANDOVER_ENABLED`). Немає вбудованих значень чи секретів.
  Не вмикати на production до перевірки/підготовки окремої БД.
- Новий ресурс `db/handover/db.changelog-master.yaml` належить самому модулю,
  не підключений до чинних чотирьох master changelogs. Два changesets створюють
  таблиці персональних grants та локального журналу їх видачі/відкликання.
  Жодних role grants/seed users або міжбазових FK.
- `AdministrativeGrantService` зберігає grant/revoke та обов'язковий локальний
  audit в одній JDBC-транзакції `handoverTransactionManager`, не chained manager.
  Перевіряє адміністратора, причину, інтервал, очікувану версію при revoke.
  `permits` повторно читає grants із БД без кешу.
- **Межа довіри:** actor role та department membership ще не інтегровані з
  автентифікованим користувачем. Service не можна відкривати HTTP-клієнту з
  довільними actorId/role. Перевірка існування/ролі адресата grant і політика
  делегування також попереду.
- Локальний authority audit ще не є центральним canonical audit/outbox relay;
  захист append-only на рівні DB-ролей/тригерів ще не реалізовано.
  Idempotency lifecycle та блокування revocation/confirmation race — попереду.

Перевірки продовження: **12 tests, 0 failures/errors**, `verify` з JaCoCo,
Checkstyle і app reactor compile успішні. Нові тести доводять disabled-default,
fail-closed конфігурацію, два застосування Liquibase (друге без змін),
constraints, durable grant/revoke, scope/version guards та rollback обох
операцій при примусовій помилці аудиту.

SQL/транзакції перевірено лише на **H2 PostgreSQL mode**; це не доказ PostgreSQL
сумісності, блокувань або готовності production. Docker engine недоступний.
Чинний локальний PostgreSQL не змінювався. Перед увімкненням — реальна окрема
scratch PostgreSQL БД та перевірка міграції/повторного запуску/rollback негативних
сценаріїв. Повні існуючі backend/frontend/E2E suites не запускалися.

## Продовження #479: persistent lifecycle та HTTP

Наведений вище H2-only стан є історичним. Поточне ядро має:

- `handovers`, версії/редакції, окремі confirmations, durable command replay,
  локальні events та notification queue, таблицю явної department membership.
  Унікальність `(department_id,incoming_date)` та `(handover_id,revision,side)`.
- Переходи `DRAFT → READY_TO_SUBMIT → AWAITING_ACCEPTANCE → COMPLETED`;
  EDIT скидає READY; RETURN/WITHDRAW створюють нову редаговану revision,
  зберігаючи попередні summary/freeze/confirmations.
- Кожна команда містить `requestKey` (UUID), `expectedVersion`, `revision`.
  Replay однакового payload повертає первинний Result, інший payload — 409.
  Хеш використовує length-prefixed поля, а не неоднозначну конкатенацію.
- Здача/прийняття, freeze/status/version, mandatory event, notification queue
  та результат replay комітяться разом. Збій audit або queue відкочує операцію.
  Статус PENDING не є доказом повідомлення/доставки.
- Персональні підтвердження перевіряють призначену сторону, роль та membership.
  Адміністративні SUBMIT/ACCEPT вимагають чинного персонального department grant
  і причини; одна особа може виконати обидві сторони. Grant рядки блокуються
  до завершення confirmation tx, серіалізуючи revoke проти підтвердження.
- Справжні actor/role читаються через `HandoverUserContext` із активної сесії
  та core UserRepository, не з request body. Створення додатково перевіряє
  активність/лікарську роль призначених користувачів та явні повноваження
  `manages_assignments` у відділенні. Роль ADMINISTRATOR сама доступу не дає.
- PostgreSQL triggers блокують UPDATE/DELETE confirmation/event/replay/authority-audit
  evidence та зміну frozen revision. Це не захист від привілейованого DB-admin,
  DDL/TRUNCATE або заміна окремої non-owner DB-ролі/backup policy.

### Реалізовані HTTP-маршрути (лише при `app.handover.enabled=true`)

| Метод | Маршрут | Поточна функція |
|---|---|---|
| POST | `/api/handovers` | Створення чернетки й явного outgoing/incoming assignment уповноваженим користувачем |
| GET | `/api/handovers/{id}` | Поточна редакція у дозволеному department scope |
| GET | `/api/handovers/{id}/revisions/{revision}` | Історичний summary/freeze та confirmations з явними actor/role/admin/reason |
| PATCH | `/api/handovers/{id}/draft` | Ручний summary і явна noIssues-декларація |
| POST | `/api/handovers/{id}/ready` | Повнота + обов'язковий source guard |
| POST | `/api/handovers/{id}/submit` | Здача редакції; звичайна або адміністративна |
| POST | `/api/handovers/{id}/accept` | Checklist, source/review guard та звичайне/адміністративне прийняття |
| POST | `/api/handovers/{id}/return` | Повернення incoming з причиною в нову revision |
| POST | `/api/handovers/{id}/withdraw` | Відкликання outgoing з причиною в нову revision |

Поточна mutation-форма: `requestKey`, `expectedVersion`, `revision`, `summary`
(обов'язковий для EDIT), `noIssues`, `checklist`, `administrative`, `reason`.
Булеві поля передавати явно. Поле `action` у внутрішньому Command не є джерелом
дії: controller задає дію виключно з HTTP-маршруту. Автор/час підтвердження
не передаються клієнтом. Revision наразі адресовано парою handover UUID + номер.
Створення ще не має durable request-key replay (повторна department/date → 409).

### Обов'язкові обмеження поточного зрізу

**Це ще не готова реалізація #479 і не дозвіл пілотного запуску.**
Немає source adapter #480: default `HandoverSourceGuard` завжди відповідає
503 `HANDOVER_SOURCES_UNAVAILABLE` для READY/SUBMIT/ACCEPT, включно з
адміністративним сценарієм. Ніякого success fallback/обходу клінічної перевірки.
У тестах успішний adapter засвідчує лише порожній синтетичний випадок.

Картки/required inclusion, їхні snapshots/reviews, live tasks, reconciliation
watermarks та freshness ще не реалізовані. Наразі не підтримуються змістовні
пацієнтські передачі; `noIssues` не доводить їх відсутності без source guard.
Не додавати production adapter, який просто повертає success.

Також попереду: історія recipient assignment/no-show, amendments, denied-action audit,
canonical central relay, notification delivery, поточна передача/список/пагінація,
`allowedActions/blockingReasons/reviewProgress/dataFreshness`, PDF і робочий UI.
Таблиця membership наразі не містить клінічних users/mapping і не засівається.
Не вмикати функцію для реальних даних через ці часткові API.

### Докази

- **25/25 handover tests**, зокрема 4 HTTP/security тести з реальною Spring
  method-security/filter chain та mocked service/core repository.
- **10/10 ArchUnit**: handover включений у feature allowlist і controller/service
  правила; repository-доступ винесено з controller до identity read adapter.
- Окрема локальна PostgreSQL scratch-БД `it_handover_20261127_core0325`:
  Liquibase 8 changesets + повторне застосування без змін; реальна конкуренція
  двох ACCEPT → один success, один 409; audit failure → rollback freeze/
  confirmation/version; command replay; негативні UPDATE/DELETE immutable evidence.
  БД містить лише синтетичні test records, залишена для повторної перевірки.
  Чотири чинні application DB та production не змінювалися.
- H2 тести додатково: queue failure rollback, повернення в нову revision,
  IDOR/роль/версії/checklist, admin обидві сторони, revoke забороняє нове прийняття.
- Checkstyle та `jacoco:check@check` успішні.
- `mvn -pl app -am clean package -DskipTests` — успішно, новий модуль включений у JAR.
  Повний регрес, live JWT/MIS/LDAP UI/E2E та production deployment не виконувалися.

Повторення opt-in PostgreSQL-тесту (потрібна окрема локальна scratch-БД,
тестовий профіль використовує лише локальний trust-login, не читає production secrets):

```text
mvn -pl app -am test -Dtest=ModuleBoundaryTest,DailyShiftTest,AdministrativeConfirmation*Test,Handover*Test -Dsurefire.failIfNoSpecifiedTests=false -Dhandover.postgres.tests=true -Dhandover.postgres.url=jdbc:postgresql://127.0.0.1:5432/it_handover_20261127_core0325
```

Тест відмовляється працювати з URL не на `127.0.0.1` або без префікса БД
`it_handover_`. Production env і credentials у цьому тесті не використовуються.

## Продовження #479: керування повноваженнями через API

`HandoverAuthorityController` / `HandoverAuthorityService` додають bootstrap,
видачу й відкликання **персональних**, не рольових повноважень. Усі маршрути
нижче доступні лише ADMINISTRATOR при увімкненому модулі; актуальна роль та
особа повторно читаються з core через `HandoverUserContext.administrator`.
HEAD_OF_DEPARTMENT не може сам надавати собі чи іншим ці повноваження.

| Метод | Маршрут від `/api/handovers/authority` | Дія |
|---|---|---|
| GET | `/departments/{department}/members/{userId}` | Поточна належність, активність, право призначень та version |
| PUT | `/departments/{department}/members/{userId}` | Явне створення/зміна/відкликання належності та права призначень |
| POST | `/grants` | Окремий персональний дозвіл адміністративного підтвердження на відділення й інтервал |
| GET | `/grants/{id}` | Scope/інтервал/відкликання та version конкретного дозволу |
| POST | `/grants/{id}/revoke` | Відкликання з expectedVersion і причиною |

Контракти запитів:

- Membership PUT: `requestKey`, `expectedVersion` (**-1** лише для створення,
  поточна version для зміни), `active`, `managesAssignments`, `reason`.
  Неактивне повноваження не може мати `managesAssignments=true`.
  При активації адресат має бути активним DOCTOR/HOD/ADMIN; відкликання
  вже наявної належності не вимагає, щоб адресат досі мав активну клінічну роль.
- Grant POST: `requestKey`, `userId`, `departmentId`, `validFrom`, `validUntil`,
  `reason`. Час — explicit offset/UTC instant, інтервал має бути чинним.
  Адресат — активний HEAD_OF_DEPARTMENT або ADMINISTRATOR. Для HOD потрібна
  активна належність саме до цього відділення. Після надання повертається
  `{id,version:0}`.
- Revoke POST: `requestKey`, `expectedVersion`, `reason`.
- Для кожної логічної мутації — новий UUID requestKey; повтор після timeout
  надсилається з тим самим ключем і payload. Результат replay стабільний,
  включно з grant, який згодом закінчився/був відкликаний. Інший payload
  із тим самим ключем → 409 `IDEMPOTENCY_CONFLICT`; stale version → 409.
- Автор і час аудиту тільки серверні. Нова належність/assignment authority
  **не створює** confirmation grant. Дозвіл лишається окремою дією з причиною.
  Інтерфейс адміністратора для цих операцій ще не реалізований.

Changesets **9–11**, новий файл `004-authority-management.sql` (старі міграції
не редагувалися): membership version, append-only before/after membership audit,
durable authority command journal, PostgreSQL append-only triggers.
Mutation + audit + replay result — одна handover JDBC-транзакція, зокрема
legacy grant/revoke приєднується до неї. Помилка будь-якого обов'язкового
запису відкочує все. Конкурентні повтори відновлюють результат переможця
після rollback програвшої транзакції.

Membership-рядки також блокуються при перевірках clinical scope, щоб
деактивація не пройшла непомітно всередині активної операції підтвердження.
Це не заміна майбутніх version/freshness/review перевірок джерел.

Поточні докази:

- **37/37 handover tests**, включно з **9 HTTP/security**; **10/10 ArchUnit**.
- Окрема PostgreSQL scratch-БД: **11 changesets**, повторне застосування;
  конкурентна видача grant з одним requestKey → один grant і одна відповідь;
  конкурентна зміна membership з одним requestKey → одна версія/одна подія.
  Membership bootstrap в PostgreSQL-тесті тепер виконується через service,
  без прямого SQL створення членства.
- H2: rollback membership/grant/revoke при audit/journal failure,
  відмова HOD/DOCTOR/NURSE керувати повноваженнями, недопустимі адресати,
  head department scope, stale versions та стабільний expired grant replay.
- Checkstyle / JaCoCo floor та `mvn -pl app -am clean package -DskipTests`
  успішні. Повний регрес і deployment не виконувалися.

Немає автоматичних memberships/grants у production або seed. Адміністратор
мусить обрати перевірений department UUID; ці endpoints не підтверджують
mapping ICU↔MIS/MED. Ручне керування не закриває джерельні й клінічні залишки
#479/#480; default source guard досі блокує READY/SUBMIT/ACCEPT з 503.
