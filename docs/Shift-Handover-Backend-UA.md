# Передача чергування — початок backend #479

27.11.2026. **Часткова реалізація фаз #479/#480/#482; не production rollout.**

**Актуальний стан:** ручний backend-цикл підтвердження, картки/перегляди,
персональні повноваження, окремі доповнення, неприбуття та перепризначення
приймача вже реалізовані й перевірені.
Нижче збережено хронологію зрізів; їхні ранні обмеження замінені наступними
розділами. Повна фаза, робочий UI і production rollout ще не завершені.

**Оновлення 03.12.2026:** окремого адміністрування членства більше немає —
`GET/PUT /authority/departments/{id}/members/{userId}` і реєстрація відділень
видалені. Особисте призначення здавача/приймача в передачі є джерелом доступу
до клінічної передачі: `HandoverService.create` ідемпотентно створює членство для
обох лікарів, а `023-handover-bootstrap.sql` доліковує наявні передачі. Публічного
`POST /api/handovers` більше немає; `HandoverService.create` лишається лише для
`next-shift`.
**Календарне підтвердження не потребує ні призначення, ні членства:** клік по
клітинці фіксує самого актора (лікар або HOD), INCOMING — після OUTGOING, одна
людина не може підписати обидві сторони. **HOD — глобальна роль** на всі
зареєстровані відділення (без окремого членства); підписувати за лікаря він не
може. Акаунти з `test` у логіні або ПІБ підтверджують зміну поза вікном
08:30–09:30; перевірка виконується на сервері.
**Архів:** фільтри `status` і `prescriptionListId` видалені; пацієнт вибирається
з MIS-реєстру `module=medication`, а не зі створених листків. **Повністю
видалені** `GET /operations`, `GET /capabilities`, `POST /handovers`, нарада
медсестри (`/huddle`, `/statistics`), її permission-коди та історичні
`handover_statistic_attestations` / `handover_huddle_attestations`
(`024-drop-handover-statistics.sql`).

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

### Обмеження попереднього зрізу (до реалізації ручного резерву)

**Це ще не готова реалізація #479 і не дозвіл пілотного запуску.**
На цьому попередньому зрізі не було source adapter #480: default `HandoverSourceGuard` відповідав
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
#479/#480. Наступний розділ описує заміну безумовного 503 явним ручним резервом.

## #479/#480: підтвердження розблоковані через явний ручний резерв

За запитом власника «Розблокуй підтвердження та продовжуй» безумовний unavailable
guard замінено **`ManualHandoverSourceGuard`**, не no-op adapter. Звичайні й
адміністративні підтвердження тепер можуть завершити реальну persistent
транзакцію **після** засвідчення ручного резерву, перевірки локальних епізодів,
особистих переглядів та окремого ознайомлення з обмеженнями джерела.
Модуль як і раніше opt-in; це не увімкнення чи deployment на production.

### Джерело ідентичності та вміст

- Новий shared read-only контракт `common/.../handovercontract/HandoverEpisodeReader`;
  ICU реалізує його через `HandoverEpisodeReadAdapter` та власний EpisodeRepository.
  Handover не імпортує ICU entities/repositories. Використовується точний UUID
  department з ICU; MIS/MED Long mapping не вигадується.
- PUT картки приймає лише `episodeId`, `inclusionReason` та ручний `content`.
  Patient/hospitalization/department/version/status/ward/bed читаються сервером
  із епізоду; чужий department → 404. Нова картка не ставить ППР автоматично.
- `content` — map 15 текстових полів:
  `state`, `changes`, `results`, `actions`, `unresolved`, `monitoring`, `next`,
  `escalation`, `attention`, `unscheduled`, `consultations`, `procedures`,
  `evacuation`, `reconstruction`, `tasks`.
  До ready потрібні всі непорожні значення або явне «немає/не застосовується».
  До 2000 символів на поле, до 50000 у serialized content; невідомі поля
  відхиляються. Це перший ручний серверний формат, не повна typed S2/task модель.
- Порожня передача потребує explicit `noIssues=true` та непорожнього summary.
  За наявності карток `noIssues=true` є суперечністю й блокує ready/submit/accept.

### Додані маршрути від `/api/handovers`

| Метод | Маршрут | Контракт |
|---|---|---|
| PUT | `/{id}/draft/patients` | `{mutation,episodeId,inclusionReason,content}`; upsert за episode у поточній revision |
| GET | `/{id}/revisions/{revision}/patients` | Серверні identity snapshots, content та reviewed для поточного користувача |
| POST | `/{id}/source/manual` | `{mutation,reason,provenance,complete:true}`; засвідчення outgoing-лікарем |
| GET | `/{id}/revisions/{revision}/source` | Manual mode, автор/час/причина/походження та обмеження |
| POST | `/{id}/source/acknowledge` | `mutation`; окреме ознайомлення приймача з ручним походженням |
| PUT | `/{id}/reviews/{snapshot}` | `mutation`; особистий явний review поточної редакції |
| DELETE | `/{id}/reviews/{snapshot}` | `mutation`; append-only unreview, не видалення історії |

`mutation` = `{requestKey,expectedVersion,revision}`. Для кожної дії потрібна
актуальна aggregate version. Для review/unreview/acknowledge body є безпосередньо
об'єктом mutation, для card/attest він вкладений у поле `mutation`.
Мутації використовують той самий durable replay/audit/queue transaction boundary.
Відкриття списку чи картки не створює review.

### Порядок роботи

1. Явні membership/assignments та чернетка; outgoing заповнює summary і картки
   (або явно відсутність суттєвих питань у порожній передачі).
2. Outgoing особисто засвідчує **повноту ручної перевірки відділення**,
   причину резерву й походження даних. Technical administrator цього не авторує.
   Сервер фіксує реальну особу/час, прив'язку до revision/content version.
3. READY/SUBMIT перевіряють повноту, attestation та спостережені локальні
   episode versions. Без резерву — 503, неповна картка — 422.
4. Incoming читає frozen source та картки, окремо підтверджує ознайомлення
   з ручним джерелом і явно переглядає **кожну** картку цієї revision.
5. ACCEPT перевіряє власні reviews фактичного accepting actor, source acknowledgement,
   checklist, версії/права та актуальний локальний episode read.
   Адміністратор із персональним дозволом не запозичує reviews іншого лікаря.
6. Будь-який EDIT/card upsert скидає attestation; READY повертається в DRAFT.
   Відома зміна episode version/identity/status після submit → 409
   `HANDOVER_SOURCE_CHANGED`, а недоступний reader → 503. Потрібні return/withdraw,
   refresh карток, нове засвідчення й повторна здача.
7. Return/withdraw клонують картки з новими snapshot UUID; старі source/card/review
   evidence зберігаються. Перегляди та acknowledgements не переносяться.

### Чого ручний режим НЕ гарантує

`mode=MANUAL_FALLBACK`, `statisticsStatus=UNAVAILABLE`: дані не маскуються під
автоматичну статистику, відсутність MIS-подій не підміняється нулем. Засвідчення
є відповідальністю лікаря, а не технічно доведеною повнотою MIS roster.
Не реалізовані автоматичні ППР/inclusion events, versioned live tasks, події
госпіталізації/переведень, клінічні пороги, typed S2 subforms, source watermarks
або числова freshness policy. Локальний ICU read не забезпечує атомарності
зі змінами іншої БД після моменту перевірки. Немає автоматичного дозування чи
зміни первинних призначень. Основний робочий UI ще не інтегрований.

Нова схема: changesets **12–15** (`005-manual-clinical-content.sql`), revision
scoped FK та PostgreSQL guards для frozen cards, attestations, acknowledgements,
append-only reviews. Старі застосовані changesets не змінювалися.

### Перевірки

- **51/51 handover tests**, зокрема **12 HTTP/security**; ICU read adapter **2/2**;
  ArchUnit **10/10** — разом **63**, без пропусків у цільовому прогоні.
- **Реальний manual guard** у H2 і dedicated PostgreSQL scratch:
  nonempty clinical handover, explicit source/reviews/acknowledgement → COMPLETED;
  source version change → 409; return/refresh/new revision → COMPLETED;
  первинний source та card bed/content залишаються frozen.
- Manual empty scenario, неповні поля, invalidated attestation, IDOR/чужий episode,
  unreview blocker, admin both sides із власним review/ack, atomic rollback
  attestation при audit failure, стабільний replay — пройдені.
- PostgreSQL **15 changesets** / H2 **12** (PostgreSQL-only guards пропущені
  лише H2); canonical content encoding/bounds перевірено окремо.
- Checkstyle common/ICU/handover та handover JaCoCo floor успішні;
  `mvn -pl app -am clean package -DskipTests` успішно.
- Episode reader у клінічних transaction тестах — синтетичний double; справжній
  ICU adapter перевірений unit-тестами. Живі клінічні записи/MIS/LDAP/production
  не читалися й не змінювалися. Full regression, live UI/E2E та CI не запускалися.

#479/#480 лишаються відкритими: це робочий ручний backend-шлях, а не завершення
автоматичної клінічної інтеграції чи клінічне/юридичне приймання пілоту.

## #479 HO-05 / основа #482: окремі доповнення завершеної передачі

`HandoverAmendmentService` / `HandoverAmendmentController` реалізують SC-06:

- Автор — призначений outgoing DOCTOR/HOD із чинним scope, фактична особа
  визначається через сесію. Створення лише для `COMPLETED` та її прийнятої
  revision; причина обов'язкова (до 500), content непорожній (до 20000).
- Окремі amendment UUID/version/status: `DRAFT → SUBMITTED → ACKNOWLEDGED`.
  Автор редагує лише DRAFT. SUBMITTED text/reason/submittedAt незмінні.
  ACKNOWLEDGED повністю незмінне; DELETE API немає.
- За замовчуванням відповідальний за ознайомлення — primary incoming doctor.
  Підтверджує власною дією саме призначений чинний DOCTOR/HOD; самопідтвердження
  автором і підпис від імені відсутнього не допускаються.
- Недоступного відповідального можна явно перепризначити до ACKNOWLEDGED:
  чинний scoped `managesAssignments`, причина, інший активний лікар цього
  відділення. Зберігається before/after відповідального й фактичний автор зміни.
  Це **не** зміна primary recipient і **не** підтвердження від його імені.
- Адміністративний exception для двох primary confirmations не розширюється
  автоматично на особисте ознайомлення з amendment. Technical ADMIN не авторує
  клінічне доповнення й не виконує personal acknowledge. Якщо має scope доступу
  до цієї передачі та окреме assignment authority, може перепризначити лікаря.
- Primary handover row **не UPDATE-иться**: версія/status/acceptedAt/recipient,
  frozen revision/source/cards та primary confirmations не змінюються.
  Нові amendment events/queue додаються окремо.
- Mutation + mandatory event + queue + protected before/after history + replay
  result — одна handover transaction. Повтор requestKey/payload повертає старий
  Result; інший payload → 409. Expected version — CAS та parent-row serialization.
  Після помилки під час acknowledge не залишається часткового підтвердження.

### Маршрути від `/api/handovers/{id}/amendments`

| Метод | Шлях | Body / результат |
|---|---|---|
| POST | порожній | `{requestKey,expectedHandoverVersion,originalRevision,content,reason}` → `{id,version,status}` |
| GET | порожній | `?page=0&size=20`, size 1–100; стабільне createdAt/id сортування, items/total |
| GET | `/{amendment}` | Scope-bound деталі, автор/роль/причина/відповідальний/status і серверні timestamps |
| PATCH | `/{amendment}` | `{requestKey,expectedVersion,content,reason}` — лише чернетка автора |
| POST | `/{amendment}/submit` | `{requestKey,expectedVersion}` — особиста дія автора |
| POST | `/{amendment}/acknowledge` | `{requestKey,expectedVersion}` — призначений відповідальний |
| POST | `/{amendment}/recipient-assignments` | `{requestKey,expectedVersion,responsibleDoctorId,reason}` — scoped assignment authority |

Після створення кожна мутація використовує **версію доповнення**, не primary
version. Усі IDs перевіряються в парі parent/amendment; чужий scope/ID → 404.
Створення перевіряє вихідну revision і primary version; draft amendments
не означають reopening незмінної завершеної передачі.

Нова схема: `006-amendments.sql`, changesets **16–18**. Окремі lifecycle,
replay та protected before/after history tables; історія пов'язана з mandatory
event IDs. PostgreSQL triggers захищають submitted/acknowledged evidence
та історію/replay від UPDATE/DELETE; не є захистом від DB-owner/DDL.

### Перевірки

- **65/65 handover tests**, включно з **15 HTTP/security**;
  ICU adapter **2/2**, ArchUnit **10/10** — разом **77**, без пропусків.
- H2: lifecycle, незмінні primary row/revision/acceptedAt, повтори/conflicts,
  pagination/IDOR/reason, scoped reassignment/actual replacement identity;
  rollback CREATE при event/queue/history/journal failure; rollback ACK
  без збереження підпису/споживання requestKey та успішний retry.
- PostgreSQL: повний amendment lifecycle із real manual primary guard,
  rewrite submitted content заборонений DB trigger; reassignment → actual new
  doctor; concurrent ACK → один success / один 409; ACK journal failure
  відкочує стан до SUBMITTED. Original primary/revision/time не змінені.
  ACK evidence/history UPDATE/DELETE негативно перевірено.
- PostgreSQL **18 changesets**, H2 **14**; reapply без змін. Старі застосовані
  SQL не редагувалися. Checkstyle / handover JaCoCo floor — успішно.
  `mvn -pl app -am clean package -DskipTests` — успішно.

Основний UI, PDF із обраними доповненнями та доставка повідомлень ще попереду.
Немає автоматичного завершення/прихованого підтвердження; PENDING queue — не
доказ доставки. Formal/КЕП/retention рішення не підміняються цією реалізацією.
Це частина #479/#482, issues не закриті; full regression/CI/deploy не запускалися.

## #479 HO-10: неприбуття та поточний приймач

`HandoverRecipientService` / `HandoverRecipientController` реалізують SC-07
для зданої, ще не прийнятої редакції:

- Outgoing DOCTOR/HOD явно фіксує `NO_SHOW` із причиною. Очікуваний лікар
  береться з актуального server assignment, автор/роль/час — із сесії/серверного
  годинника. Це повідомлення користувача, не автоматичний висновок за таймером.
- Поки `noShow=true`, ACCEPT блокується кодом `HANDOVER_RECIPIENT_UNRESOLVED`,
  включно з адміністративним сценарієм. Сам адміністративний підпис не
  приховує/не вирішує неприбуття.
- Лише scoped `managesAssignments` у DOCTOR/HOD/ADMIN може явно призначити
  іншого чинного DOCTOR/HOD цього відділення із причиною. Роль HOD сама собою
  недостатня; ADMIN також потребує дозволеного clinical scope для цієї передачі.
  Не можна призначити outgoing, чинного того самого recipient або чужого лікаря.
- Здані source/cards/revision/outgoing confirmation не перебудовуються.
  Original scheduled incoming залишається в `incoming_doctor_id`; окремий
  `current_incoming_doctor_id` задає актуальну відповідальність. API `incomingDoctorId`
  тепер показує effective recipient, `originalIncomingDoctorId` — початкового.
- Кожне перепризначення збільшує `assignmentEpoch`, скидає поточний no-show
  blocker і створює окремий immutable assignment event. Це вирішення
  **відповідальності**, не доказ фактичного прибуття чи доставки повідомлення.
- Новий приймач переглядає ті самі frozen cards і окремо ознайомлюється з
  ручним джерелом **у новому epoch**. Якщо старого приймача призначено повторно,
  його попередні reviews/ack не відновлюються автоматично.
- Старий приймач не може прийняти/повернути або створити review/ack за новою
  роллю без належних прав; історичні записи не видаляються.
- Після `COMPLETED` перепризначення primary recipient заборонено. Подальша
  передача відповідальності за D-13 не вигадується й цим зрізом не реалізована.

### Маршрути від `/api/handovers/{id}`

| Метод | Шлях | Body / результат |
|---|---|---|
| POST | `/exceptions` | `{type:"NO_SHOW",mutation,reason}`; інший/відсутній type відхиляється |
| GET | `/exceptions` | `?page=0&size=20`, size 1–100; immutable no-show history та resolution assignment ID |
| POST | `/recipient-assignments` | `{mutation,doctorId,reason}`; нова відповідальність до прийняття |
| GET | `/recipient-assignments` | Bounded history з original/current IDs, epoch, actual actor/reason/time |

`mutation` = `{requestKey,expectedVersion,revision}`. Response мутації —
актуальний aggregate Result, подробиці й no-show/epoch — у GET handover/history.
Audit event ID одночасно є ID no-show/assignment evidence; notification queue,
evidence та replay комітяться атомарно. Повтор не дублює epoch/history.
Невдалий evidence/audit/queue/journal write відкочує flag/recipient/version.
Concurrent ACCEPT/reassign серіалізовані на parent row: одна сумісна дія,
інша — 409. Новий recipient особисто приймає або застосовується вже погоджений
явний primary administrative exception — без запозичення чужих reviews.

### Expand migration і збереження старого прогресу

`007-recipient-exceptions.sql`, changesets **19–23**: effective recipient,
epoch/no-show state з CHECK constraints, immutable operational evidence,
review epoch і нові `handover_recipient_source_acks`.

Старі `handover_source_acknowledgements` **не змінюються й не видаляються**.
Їхні id/actor/time/source копіюються в epoch 0 нової таблиці окремим backfill
changeset. Новий код записує/читає recipient-scoped acks; це дозволяє відрізнити
нове призначення тієї самої людини від старого. Backfill не створює нових
лікарських підписів і не підміняє попередній час міграційним.

**Сумісність:** після використання recipient reassignment не запускати змішані
старі/new writers і не відкочувати enabled модуль на старий JAR, який не знає
effective recipient/epoch. Старий код може інакше визначити приймача.
Це обмеження майбутнього rollout/rollback; production зараз не змінювався,
feature flag лишається opt-in.

### Перевірки

- **81/81 handover tests**, включно з **18 HTTP/security**; ICU read adapter
  **2/2**, ArchUnit **10/10** — разом **93**, без пропусків.
- H2: no-show blocker/admin no-show guard, scoped assignment/роль/IDOR,
  незмінні source/cards/outgoing proof, особисті нові reviews/ack,
  повернення того самого recipient без відновлення старого прогресу,
  no-show resolution після return/new revision, replay та rollback evidence.
- Controlled previous-layout upgrade fixture: старий source acknowledgement
  зберігає ID/time/actor у epoch 0 та після migration дозволяє законне
  прийняття первинним лікарем — без втрати наявного прогресу.
- Dedicated PostgreSQL scratch: **23 changesets**, reapply; справжній
  manual guard, no-show → assign → нові reviews/ack; evidence failure rollback,
  concurrent ACCEPT/reassign → success + 409; immutable no-show/assignment
  UPDATE/DELETE; legacy acknowledgement backfill consistency.
- H2 виконує **18 changesets** (PostgreSQL guards не симулюються).
  Checkstyle / JaCoCo floor та clean app package успішні.

No-show UI, канали/строки escalation, фактична доставка й D-13 наступна передача
після temporary accept ще попереду. Лише enqueue не позначається «доставлено».
Full regression/live UI/E2E/CI/deploy не запускалися; issues лишаються відкритими.

## Read-only current/list/progress APIs

`HandoverQueryService` / `HandoverQueryController`, без змін міграції:

- `GET /api/handovers/current?departmentId={uuid}` — чинна зміна `DailyShift.containing`, **08:00 Europe/Kyiv**, тобто `[08:00, 08:00 next date)`; вибір існуючого aggregate, **без implicit creation**. Empty current → порожній результат, не 404/створення. Відповідь містить `handover`, `role`, `shift`, `progress`, `noImplicitCreation=true`. Немає доступу до відділення → 404.
- `GET /api/handovers?departmentId={uuid}&from=yyyy-MM-dd&to=yyyy-MM-dd&page=0&size=20` — scope-checked list; `from/to` inclusive; додаткові фільтри `outgoingDoctorId`, `incomingDoctorId`, `patientId`; `page>=0`, size 1–100; `ORDER BY incoming_date DESC, created_at DESC, id`; response `{items,total,page,size}`. `items` містять Result; історичні revisions окремо.
- `GET /api/handovers/{id}/progress` — scope-checked fresh read, без змін і fake refresh.

`progress` завжди містить `allowedActions`, `blockingReasons`, `reviewProgress`, `dataFreshness`. Core allowedActions розраховується зі стану + фактичної ролі/scope + тих самих completeness/source guards: `EDIT`, `READY`, `SUBMIT`, `ACCEPT`, `RETURN`, `WITHDRAW`, а також `NO_SHOW`, `RECIPIENT_ASSIGN`, `REVIEW`, `SOURCE_ACK`, `AMEND`, коли backend policy дозволяє. Personal/administrative вимоги, обов'язкова причина, checklist/ack/version усе одно перевіряються під час mutation. `blockingReasons={code,message}` не приховує джерельні/no-show/completeness блокери. `reviewProgress={totalCards,reviewedCards,unreviewedCards,sourceAcknowledged}` стосується **особистого actor + revision + assignmentEpoch**; latest unreview домінує.
`dataFreshness={status,manual,sourceType,contentVersion,sourceRevision,sourceAttestationId,attestedAt,frozenAt,note}`. Завжди чесно `manual=true`, `sourceType=MANUAL_FALLBACK`; `UNVERIFIED`, `MANUAL_ATTESTED`, `MANUAL_FROZEN` або `UNKNOWN`, а збої у `blockingReasons`; **CURRENT не повертається без верифікованого джерела**. Read query не заявляє автоматичну повноту MIS, не поновлює source snapshot і не фабрикує fresh timestamp. Перевірка зданої картки все одно re-reads ICU read contract на server перед mutation.

Ролі HTTP `DOCTOR`, `HEAD_OF_DEPARTMENT`, `ADMINISTRATOR`; окрема особиста policy рішення та scope застосовується поверх. Невідомий/чужий ID → 404; некоректні filters → 400. Read-only transactions; не повертається PII недоступного scope або raw error. Full regression/live UI/E2E/CI/deploy не запускалися.

## #482 Immutable concrete-revision PDF artifacts (HO-13)

`HandoverReportService` / `HandoverReportController`, `008-report-artifacts.sql`:

- `POST /api/handovers/{id}/reports` `{requestKey,revision,includedAmendments}` — exact numeric revision (not a live re-render), explicit duplicate-free list; `[]` explicitly selects none. Caller role is clinical and object scope is rechecked; concrete `revisionId` UUID from source sketch maps to existing numeric `revision` in this model. A report can be generated only for `frozen_at` + exactly both OUTGOING and INCOMING confirmations; no current aggregate fields are substituted.
- Only matching parent + same `originalRevision`, `status=ACKNOWLEDGED` amendments can be included; no automatic latest/draft/submitted inclusion. Caller ordering is retained and covered by payload hash. **No unconfirmed clinical data, fabricated statistic, zero, task, source, memo or numeric zero replacement.** Missing values are `UNAVAILABLE`, original scheduled recipient is not rewritten, original memo remains a separate read-only resource and nothing in it is changed.
- PDF A4, Unicode `DejaVuSans` embedded; complete summary, full 15 fields per card, no clipping/truncation; patient episode identity, source/manual attestation, two actual confirmations incl. administrative identity/replaced doctor/reason, no-show/temporary recipient history, revision event history, explicitly included amendment full text and acknowledgement; no external fetch, no MIS write. Printed header and immutable revision metadata.
- `GET /api/handovers/{id}/reports?page=0&size=20` print history; `GET .../reports/{reportId}` metadata; `GET .../reports/{reportId}/pdf` `application/pdf`, `Content-Disposition`, `Content-Length`, `ETag=sha256`. No update/delete/print-regeneration API.
- `requestKey` retry returns the previously stored artifact; same key + different revision/ordered inclusion → 409. Cross-parent/unscoped ID → 404. Parent row lock serializes generation. PDF bytes, source manifest, author, time, file/hash are insert-only. `REPORT_GENERATED` mandatory audit + notification queue + artifact + inclusions + replay result share one handover transaction; any failure rolls back all. `handover_notifications` PENDING is **not** proof of external delivery.
- Liquibase `008`, changesets **24–26**, PostgreSQL triggers for append-only report/manifest; no application-side mutable ORM; original confirmed revision/amendment source evidence is not rewritten. Explicit original memo prototype remains outside generated report.
- No separate actual production admin UI or original-memo production route is added here; no clinical legal approval/full regression/live PDF browser print/E2E/CI/deploy performed. `UNKNOWN` automatic source remains `UNAVAILABLE`, not `CURRENT`.

## `GET /api/handovers/{id}/history`

Scope-checked read-only canonical `handover_events`, `page=0&size=20`, size 1–100, `ORDER BY occurred_at,id`, `{items,total,page,size}`. Fields `id,handoverId,revision,actorId,actorRole,action,reason,occurredAt`; no clinical attachments/raw source data/unknown raw errors. This is append-only event history, not a substitute for frozen revision/amendment/recipient/report evidence. No automatic refresh or read audit generated by this query.
