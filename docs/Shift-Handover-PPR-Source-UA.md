# ППР/source workflow

> **Застаріло з 2026-11-30.** ICU-епізодів у «Передачі зміни» більше немає: episode-PPR (`/api/handovers/ppr/{episodeId}`) видалено, чинний контракт — list-scoped `PUT /api/handovers/ppr/lists/{listId}` (`handover_list_ppr_flags` / `handover_list_ppr_events`). Див. AGENTS.md, запис за 2026-11-30. Цей документ лишається як історичний опис.

## Реалізований контракт

- ППР — явне локальне рішення лікаря для **UUID епізоду**, не автоматичний ризик.
- Встановлення дозволене для `ACTIVE` епізоду, доступного у явно вказаному відділенні.
- Модуль читає identity/version епізоду через `HandoverEpisodeReader`; ICU/MIS/LDAP не змінюються.
- `PUT /api/handovers/ppr/{episodeId}`: `departmentId`, `requestKey`, `expectedSourceVersion`, `active`, `reason`.
- Лише DOCTOR/HEAD_OF_DEPARTMENT із доступом до відділення, а також ADMINISTRATOR без додаткових повноважень можуть змінювати ознаку.
- `GET /api/handovers/ppr/{episodeId}/history?departmentId=…`: scoped append-only історія.
- Немає історії → `UNKNOWN`, не `false`. Явне зняття має власного автора, причину, час і версію.
- Повтор exact actor/request/content повертає первинну подію; інший payload або застаріла версія відхиляються.

## Включення та нові дані

1. Якщо поточна передача редагована, активне ППР додає картку епізоду не більше одного разу.
2. Клінічний зміст не синтезується: початкова картка містить порожній content, потребує ручного заповнення й перевірки.
3. За відсутності редагованої поточної передачі стан ППР зберігається для наступного явного створення.
4. Нове явне створення та нова редакція після RETURN/WITHDRAW враховують активні ППР.
5. Після submit склад frozen revision не переписується: записується pending source change, прийняття блокується.
6. Зняття ППР не видаляє картку, відкриті завдання, вихідні підтвердження або історію.
7. Автоматична картка містить останній відомий identity snapshot. Це не твердження `CURRENT`:
   перед підтвердженням наявний source guard повторно перевіряє чинний епізод/version/status/department.

## Схема

Нова міграція `012-episode-ppr.sql`, changesets 37–39:
`handover_ppr_flags` (поточна проєкція), `handover_ppr_events` (незмінні рішення/replay),
PostgreSQL trigger заборони update/delete історії.
Міграція `013-source-materiality.sql`, changesets 40–43: правила/історія суттєвості,
`materiality_policy` на події джерела та trigger заборони переписування рішень.
Міграція `014-statistic-attestations.sql`, changesets 44–45: append-only ручні статистичні
атестації з автором/походженням і PostgreSQL trigger.
Міграція `015-department-names.sql`, changeset 46: людські назви відділень (реєстр `handover_departments`).
Реєстр handover має **54 changesets**; на H2 застосовуються 43, 11 — PostgreSQL-only (triggers).

## Суттєвість подій джерел

- `handover_source_materiality_rules` — поточне явне рішення власника для пари `(source, eventType, department)`.
- `handover_source_materiality_decisions` — append-only історія рішень: автор, посилання на погодження, `requestKey`, час.
- `PUT /api/handovers/materiality-rules` (ADMINISTRATOR) реєструє рішення; адміністратор **не** визначає клінічні критерії, лише фіксує погоджене власником.
- `GET /api/handovers/materiality-rules?departmentId=…` — читання чинних правил у межах відділення.
- Кожна подія зберігає `materiality_policy`: `MATERIAL`, `NOT_MATERIAL`, `RULE_NOT_CONFIGURED` або `PLAN_BASELINE`.
- **Немає правила → `RULE_NOT_CONFIGURED`**: подія зберігається, але не створює pending source change і не блокує прийняття. Це відсутність правила, а не рішення «несуттєво».
- `PLAN_BASELINE` застосовується лише до явних `PPR_ADDED`/`PPR_REMOVED` із джерела `MANUAL_PPR`: нормативний план §7 прямо відносить встановлення/зняття ППР до істотних подій. Це не клінічне погодження; повний перелік і допустима затримка лишаються за D-10.
- Явне правило відділення перекриває baseline (наприклад, `NOT_MATERIAL` для `PPR_ADDED`).

## Підсумок наради (статистика)

`GET /api/handovers/{id}/statistics` повертає 8 показників §9.3, кожен із `status`, `source`, `unit`, `asOf` і `note`:

- `LOCAL_MEASURED` — лише «Пацієнти ППР»: унікальні активні епізоди локального реєстру ППР у відділенні. Це не кількість карток і не клінічне охоплення.
- `MANUAL_ATTESTED` — явний ручний резерв для госпіталізацій, виписок, переведень у ВАІТ і загальної кількості пацієнтів: лікар відділення вказує значення, час, перевірене походження й причину; зберігається реальний `authorId`/`authorRole`, replay точний, історія append-only. Технічний адміністратор без клінічного доступу не може писати. Це не автоматичне джерело.
- `UNAVAILABLE` — решта показників без погодженого джерела: інші ситуації уваги.
- `RULE_NOT_CONFIGURED` — пацієнти в ПІТ (D-07) і відхилення температури/АТ/болю: погоджених правил немає; ручне значення для них не приймається.

Недоступний показник повертається з `value = null`, а не `0`. Вихідний інтервал — напіввідкритий `[start; end)` у `Europe/Kyiv`.

## Докази та межі

- H2 regression: activation/replay/stale version/removal/scope, retained state for explicit next creation,
  new PPR after submit and inclusion only into the returned revision.
- Суттєвість: `HandoverExtendedSourceTaskTest.onlyExplicitlyApprovedMaterialEventTypesBlockAndMissingRuleIsNeverGuessed`
  (немає правила → `RULE_NOT_CONFIGURED`, явне правило → блокування, відмова неадміністратору) і
  `HandoverStatisticsTest.planBaselineCoversExplicitPprOnlyAndDepartmentRuleOverridesIt`.
- Статистика: `HandoverStatisticsTest` (8 показників, `null` + `UNAVAILABLE`/`RULE_NOT_CONFIGURED`, відділеннєва ізоляція)
  і `HandoverMeetingSummary.test.tsx` (UI не показує 0 для недоступного).
- PostgreSQL migration/immutable/concurrency suites запускаються opt-in на окремому локальному scratch cluster.
- `tests/scripts/handover-server-e2e.cjs` — реальний JAR/HTTP/cookie локальний стенд із синтетичними БД,
  MIS sidecar та випадковими локальними credentials у пам'яті. Запуск/результат фіксується окремо;
  сам файл не є доказом проходження.
- `tests/scripts/handover-browser-e2e.cjs` + `tests/handover-fullstack.config.ts` — реальний браузерний
  сценарій проти реального backend: login, завантаження передачі, особисте ознайомлення з джерелом,
  прийняття; одноразові БД і синтетичні користувачі.

Це **не** автоматичне визначення ППР за клінічними порогами, не зовнішня MIS-подія і не автоматична
синхронізація виписки/переведення без події. Автоматичне включення non-PPR пацієнта за подією завдання
реалізоване на сервері (`HandoverTaskService` додає картку з причиною `TASK`, не змінюючи ППР); окремий
UI-фільтр «Інші питання» ще не реалізований. Статистика госпіталізацій/виписок/переведень і погоджені
клінічні пороги лишаються відкритими. Повний structured S2 з клінічним прийманням — окрема робота з AC-матриці.

Фактичний клінічний пілот і rollout цим документом не підтверджуються.
