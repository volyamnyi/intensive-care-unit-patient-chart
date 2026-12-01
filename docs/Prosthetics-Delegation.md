# Делегування процесів протезування

Реалізація рішень власника від 2026-12-01 (Issues #496–#503).

## Права

| Код | Призначення | Типові носії |
|---|---|---|
| `PROSTHETICS_INSTANCE_DELEGATE` | створити заявку на передачу **власного** відкритого процесу | протезист |
| `PROSTHETICS_INSTANCE_RECEIVE` | прийняти або відхилити заявку | протезист |
| `PROSTHETICS_INSTANCE_FORCE_DELEGATE` | примусово перепризначити **чужий** відкритий процес | адміністратор протезування |

Усі три дозволи за замовчуванням **вимкнені**. На живій базі їх видає адміністратор через
«Адміністрування → Доступи та ролі». Отримувач додатково повинен мати
`PROSTHETICS_STEP_COMPLETE` (інакше він не зможе працювати з процесом) та доступ до модуля
(`PROSTHETICS_DASHBOARD` або `MODULE_PROSTHETICS_ACCESS`).

## Життєвий цикл

```
PENDING ──accept──► ACCEPTED     (відповідальність переходить)
   ├────decline──► DECLINED
   ├────cancel───► CANCELLED
   ├────expiry───► EXPIRED
   └────revoke───► INVALID
```

- Заявка **не змінює** `assignedUserId`; до приймання власником лишається відправник.
- Один `PENDING` на інстанс (частковий уникальний індекс `uq_delegation_pending_instance`).
- Пакет: 1–20 різних процесів; приймання/відхилення — цілою заявкою.
- Строк дії — 72 години. Прострочена заявка не приймається.
- Причина: вільний текст до 500 символів; для звичайної передачі необов’язкова, для
  примусової — обов’язкова.
- Первинний відповідальний успадковується від кореня ланцюга (`parent_instance_id`) і
  ніколи не переписується делегуванням.
- Історія — канонічний аудит (`audit_events`); окремого доменного ledger немає. Запис
  аудиту для `offer`/`accept` є строгим: якщо outbox-рядок не записався, операція
  відкочується.

## API

База: `/api/prosthesis-manufacturing`.

| Метод | Шлях | Опис |
|---|---|---|
| POST | `/delegations` | створити заявку (`requestKey`, `recipientUserId`, `items`, `reason?`, `force?`) |
| POST | `/delegations/{id}/accept` | прийняти заявку |
| POST | `/delegations/{id}/decline` | відхилити заявку |
| POST | `/delegations/{id}/cancel` | скасувати заявку |
| GET | `/delegations/incoming` | вхідні заявки |
| GET | `/delegations/outgoing` | вихідні заявки |
| GET | `/delegations/eligible-instances?scope=own\|all` | процеси для передачі; `all` — лише з `FORCE_DELEGATE` |
| GET | `/delegations/recipients` | активні отримувачі з `RECEIVE` + `STEP_COMPLETE` |
| GET | `/instances/{id}/transfers` | scoped-історія переходів без `AUDIT_ACCESS` |

`POST /delegations` повертає `201` зі статусом `PENDING`; повтор із тим самим `requestKey`
повертає ту саму заявку. `accept`/`decline` ідемпотентні.

`GET /instances/{id}/transfers` повертає `originalUserId` і `currentUserId`, а також
переходи `fromUserId → toUserId` з актором і часом. Джерело — `core.audit_events` плюс ще
не доставлені рядки prosth-outbox, тому перехід видно одразу після коміту.

## Інтерфейс

- `/prosthetics` → кнопка **«Делегувати процеси»** (за `DELEGATE` або `FORCE_DELEGATE`).
  Діалог має вкладки «Мої процеси», «Вхідні», «Вихідні»; для `FORCE_DELEGATE` є режим
  примусової передачі з обов’язковою причиною.
- `/prosthetics/process/{id}/history` → секція **«Передачі відповідальності»** з первинним і
  поточним відповідальним та історією переходів.

## Сумісність і розгортання

- `GET /instances` і `GET /instances/page` не змінені; отримувач без `DELEGATE` бачить
  переданий процес у звичайному списку «Мої».
- Після приймання старий відповідальний отримує серверну відмову на запис у процес
  (спільне блокування інстансу + повторна перевірка власника).
- `ProductionReadService` і звіти продовжують групувати навантаження за **поточним**
  відповідальним; авторство завершених кроків (`completedBy`) не переписується.
- Міграція `prosth/042` робить backfill `original_assigned_user_id` від кореня ланцюга
  один раз. Під час змішаного розгортання старий writer ще може створити інстанс без
  `original_assigned_user_id`; після зупинки старих writer-ів backfill треба повторити
  (forward-fix, а не відкат схеми) — див. `docs/Production-Deployment-Runbook.md` §§2, F.9.
- Нових NULL-origin від нового коду не виникає: `FlowInstanceService.create` і
  `createBrakAndBranch` пишуть значення від кореня; для невідомого походження лишається
  `NULL`, і це не дає права розпоряджатися процесом.

## Матриця доказів

Скорочення: **API** — `tests/specs/api/delegation-access.spec.ts` (18 тестів),
**UI** — `tests/specs/prosthetics/delegation-ui.spec.ts` (1 тест),
**IT** - `DelegationIntegrationTest` (4 тести) +
`DelegationStrictAuditIntegrationTest` (1 тест), разом 4;
**Unit** — `DelegationServiceTest` (9 тестів).

| Бізнес-рішення / сценарій | Доказ | Результат |
|---|---|---|
| Заявка не змінює власника; `accept` змінює атомарно | API «offer does not transfer…», IT «offerLeavesOwnerUntouched…», Unit «offerCreatesPending…» | ✅ |
| Пакет 1–20 процесів, приймання цілком | API «batch is all-or-nothing…», API «accept fails atomically when a batched instance becomes terminal after the offer» | ✅ |
| Отримувач без `RECEIVE` не пропонується; втрата після вибору → 422/`INVALID` | API «initial recipient without RECEIVE…», API «recipient losing RECEIVE…» | ✅ |
| Отримувач без `STEP_COMPLETE` не пропонується; `offer` → 422 | API «recipient without STEP_COMPLETE…» | ✅ |
| Чужий процес не розкривається; прямий POST → 404 | API «foreign instance is not disclosed» | ✅ |
| Термінальний процес відсутній у виборі; застарілий POST → 422 | API «terminal instance cannot be delegated» | ✅ |
| Після `accept` старий власник не пише; командний читач бачить нового, але не має права передачі | API «after acceptance the old owner cannot write…» | ✅ |
| A→B→C зберігає первинного; decline/cancel не змінюють власника | API «A to B to C…», «recipient can decline…», «initiator can cancel…», IT «chainInheritsOriginalOwner» | ✅ |
| Попередній власник не може скасувати чужу заявку | API «previous owner cannot cancel…» | ✅ |
| Примусова передача: `FORCE_DELEGATE`, причина, аудит актора-адміністратора, приймання отримувачем | API «forced transfer…» (перевіряє `actorLogin` у `audit_events` і `actorUserId` у scoped-історії) | ✅ |
| 72-годинний строк: `accept` після expiry → `EXPIRED`, власник не змінюється; фонова позначка | IT «expiredRequestIsMarked…», IT «expirySweepMarksOverdueRequestAndWritesScheduledAudit», Unit «expirySweepMarksOverdue…», UI «hides decision buttons for an expired…» | ✅ |
| Повтор із тим самим `requestKey` повертає ту саму заявку, зокрема конкурентно | API «concurrent offers with the same request key…» (PostgreSQL advisory lock) | ✅ |
| Конкурентні `offer`/`accept` не створюють двох переходів | API «concurrent offers leave exactly one pending request», «concurrent accepts are idempotent» | ✅ |
| UI: A надсилає, B приймає, процес зникає в A і відкривається в B | UI (два браузерні контексти, перехід у wizard) | ✅ |
| Аудит: `offer`/`accept`/`decline`/`cancel`/`expire`/`force`, `assignedUserId` у safe allowlist, scoped-читання без `AUDIT_ACCESS`; збій строгого запису відкочує `accept` | `AuditActionCatalogTest`, `AuditCoverageGateIntegrationTest` 3/3, API scoped-історія, IT `acceptRollsBackOwnerAndRequestWhenStrictAuditWriteFails` | ✅ |

### Виконані команди

- `mvn -pl prosthesis-manufacturing -am test` — prosthesis-manufacturing **405 тестів,
  0 failures/errors** (common у складі reactor — green).
- `mvn -pl prosthesis-manufacturing -am test -Pintegration-test -Dtest=DelegationIntegrationTest,DelegationStrictAuditIntegrationTest`
  на scratch PostgreSQL — **5/5** (4 життєвий цикл + 1 strict-audit rollback).
- `mvn -pl icu-chart -am test -Pintegration-test -Dtest=AuditCoverageGateIntegrationTest` —
  **3/3**.
- `mvn -pl app -am test -Dtest=ModuleBoundaryTest` — **10/10**.
- `npx playwright test tests/specs/api/delegation-access.spec.ts --project=api-chromium`
  — **18/18**; `delegation-ui.spec.ts --project=prosthetics-chromium` — **1/1**.
- `npm t` — **147 файлів / 1261 тест**; `npm run lint` — 0 errors;
  `npx tsc --noEmit` — clean; `npm run build` — green.

Строгий аудит делегування використовує `prostheticsAuditEventWriter` у тій самій
prosth-транзакції, що й зміна власника. Негативний тест
`DelegationStrictAuditIntegrationTest` доводить: коли append кидає виняток,
`accept` відкочується — власник лишається A, заявка лишається `PENDING`.

## Відомі обмеження

- Пакетна заявка пише **одну** подію `offer`/`force` з `relatedEntities` на кожен
  інстанс, а не окрему подію на item зі спільним `auditId`: `audit_events.audit_id` —
  первинний ключ, тому однаковий `auditId` для кількох рядків неможливий. Переходи
  `accept` пишуться окремо на кожен інстанс.
- Діалог делегування завантажує перші 100 доступних процесів і перші 50 заявок;
  дашборд `/prosthetics` гортає всі сторінки `/instances/page`. Для більших обсягів
  пагінація діалогу — окреме доопрацювання.
- Примусова заявка не з’являється у «Вихідних» попереднього власника (там лише
  заявки, де він ініціатор). Він не має вето; про заявку дізнається від адміністратора
  або зі зміни відповідального після приймання.
- Browser-only чернетки кроку не переносяться разом із процесом; новий відповідальний
  бачить лише збережені серверні дані.
- Якщо походження старого процесу невідоме, `original_assigned_user_id` лишається
  `NULL`; UI показує «Користувач #…» або «Невідомо», а не вигаданого власника.
- Права читаються з локального кеша `PermissionService`; відкликання, зафіксоване до
  фінальної перевірки `accept`, блокує заявку (`INVALID`), після неї — впливає лише на
  майбутні операції. Міжбазового 2PC між `core` і `prosth` немає (chained manager).
- Причина відхилення (`decline.reason`) приймається контрактом, але не зберігається
  окремим полем; рішення фіксується статусом і аудитом.