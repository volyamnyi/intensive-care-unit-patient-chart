# Перевірка обладнання — реєстр інтеграції (EQ-01/20)

> **Оновлення 17.12.2026.** Модуль увімкнено в `main`. Назва гілки більше не впливає на доступність. Перевірки SHA, кореня репозиторію та прав залишаються чинними. Нижче наведено історичний звіт про розробку до злиття.

**Задача:** #520 · EQ-01 — перевірити локальну гілку, архів і сумісність із фактичним HEAD
**Епік:** #519
**Гілка:** `feature-equipment-checks` (`refs/heads/feature-equipment-checks`)
**Стартовий SHA:** `35fd4dad87497c797a23db610672ef8510696924`
**Статус цього кроку:** EQ-01–EQ-20 виконано (перевірка, provenance, міграції, права, аудит/транзакції, адмін-доступ, створення перевірок, картка/маршрут/форма, журнал за київською добою, друк ЗП-СОП-14-14/05, виправлення з ревізіями, інвентаризація кабінетів, виведення та заміна, графік за Києвом, звіт керівника, отримувачі, попередній перегляд листів, ручний тест листа через тестовий транспорт, повний E2E/регресії/OFF на PostgreSQL 16, фінальна звірка й документація). Ручні AD/SMTP/фізичний друк — `PENDING MANUAL`; файли в реєстрі мають відповідний стан (`planned`/`added`/`changed`).
**Дата:** 2026-12-12

> Це локальний документ гілки. Push, PR, merge, rebase, теги, CI, публікація збірки та розгортання не виконувалися. Архів і робочі дані не додаються в git.

## Рішення власника (2026-12-12)

- **Реальний довідник дозволено.** `023-equipment-checks.sql` використовує наданий довідник: 9 приміщень і 89 позицій з реальними назвами. Заборону на копії реальних довідників знято; довідник використовується як надано і не публікується окремим записом у GitHub.
- **Тільки поточна гілка.** Функціонал впроваджується виключно в локальній `refs/heads/feature-equipment-checks`. Інші гілки, `main`, віддалені ref-и та спільні середовища не отримують код, міграції, права, маршрути чи фонові ефекти.
- **Злиття з `main` — лише за явною вказівкою власника.** Без такої вказівки merge, push, PR, rebase, cherry-pick і перенесення комітів у `main` заборонені; `main` не змінюється.

## 1. Перевірка робочої копії

| Перевірка | Значення |
|---|---|
| Корінь проєкту | `C:/projects/intensive-care-unit-patient-chart` |
| Ідентичність репозиторію | `volyamnyi/intensive-care-unit-patient-chart` (через GitHub API, без виведення remote URL з обліковими даними) |
| `git symbolic-ref --quiet HEAD` | `refs/heads/feature-equipment-checks` |
| `git rev-parse HEAD` | `35fd4dad87497c797a23db610672ef8510696924` |
| Стан індексу | порожній (`git diff --cached --stat` — без змін) |
| Відстежувані зміни | 0 (`git diff --stat` — без змін) |
| Detached HEAD | ні |
| Інші локальні гілки | див. таблицю нижче |
| Remote `main` на момент перевірки | `35fd4dad` (той самий коміт) |

Локальні ref-и до першого редагування:

| Ref | SHA |
|---|---|
| `refs/heads/feature-equipment-checks` | `35fd4dad87497c797a23db610672ef8510696924` |
| `refs/heads/main` | `35fd4dad87497c797a23db610672ef8510696924` |
| `refs/heads/feat/medication-sheet-backend` | `4a55ec75b0aac7932dcef6499cd0eacf02c1e72e` |
| `refs/heads/opencode/curious-garden` | `8a2b94d1cd8b7a2fe23078f73ffa2e4118a8da39` |
| `refs/heads/opencode/lucky-river` | `f1b674317accd2f62ac83d689923bf883123b897` |
| `refs/heads/test-plan-ci` | `d49a7e44b38a6dd8cd6bcae1845b79d9f0bb5c2b` |

Жоден із цих ref-ів не змінювався. `main` не є робочою гілкою; перемикання не виконувалося.

Невідстежувані файли до першого редагування (вміст не читався й не копіювався):

- `.tmp_issue462.txt`, `.tmp_patients.txt`, `backend/cp-common.txt`
- `ci-logs/`, `ci-triage/`, `codebase_examples/`, `docs/logs/`
- `docs/Supercare_Shift_Handover_Full_Plan_UA.md`
- `docs/Етапи техн. процесу.docx`
- `docs/Попередній план ТЗ, узгоджене з візуалом.md`
- `docs/приклад_БД (2).ppt`
- `measurement-master-main/`
- `supercare-equipment-handoff (1).zip` — **ігнорується** `.gitignore:27 (*.zip)`, у git не потрапляє

Локальні інструкції: кореневий `AGENTS.md` перевірено. Окремих `AGENTS.md`/`CLAUDE.md`/`.cursorrules` у каталогах, яких торкнеться робота, немає.

## 2. Архів джерела

| Параметр | Значення |
|---|---|
| Файл | `supercare-equipment-handoff (1).zip` (корінь проєкту, git-ignored) |
| Розмір | 88 905 байт |
| SHA-256 | `4a35840a12d505b49707932ba5f961f5dd260b526d2cabcf0afffc143da7c5dc` |
| Очікуваний SHA-256 з епіка | `4a35840a12d505b49707932ba5f961f5dd260b526d2cabcf0afffc143da7c5dc` |
| Результат | **збігається** |
| Розпакування | окремий тимчасовий каталог поза робочим деревом (`%TEMP%/opencode/equipment-handoff-520`) |
| У git | не додається; архів уже покритий `*.zip` |

Інвентаризація 41/41:

| Група | Кількість | Склад |
|---|---:|---|
| README | 1 | `README-UA.md` |
| `module/` Java | 8 | контролери `Equipment*Controller.java` |
| `module/` SQL | 10 | `023`–`032` у `db/changelog/core/` |
| `module/` TSX | 10 | 9 сторінок + `EquipmentJournal.test.tsx` |
| `module/` CSS | 2 | `equipment-checks.css`, `equipment-print.css` |
| `module/` PNG | 2 | `print-contacts.png`, `print-heading.png` |
| `shared/` | 8 | 4 Java, 1 YAML, 3 TSX |
| **Разом** | **41** | |

Кодування: 39/39 текстових файлів — валідний UTF-8 без BOM. Два PNG перевірено як бінарні ресурси.

## 3. Початкові перевірки середовища

| Компонент | Фактично | Орієнтир репозиторію | Відхилення |
|---|---|---|---|
| JDK | 25.0.4 LTS | 25 | немає |
| Maven | 3.9.16 | Maven (версія не фіксована) | немає |
| Node.js | **24.18.0** | 22 | локальне відхилення; CI використовує Node 22 |
| npm | **12.0.2** | — | локальне відхилення |
| PostgreSQL client | **18.4** | 16 | локальне відхилення; інтеграційні перевірки мають іти на PG 16-сумісній схемі/БД |

Команди та результати (до будь-яких змін коду):

| Команда | Каталог | Результат |
|---|---|---|
| `mvn compile` | `backend` | **BUILD SUCCESS** |
| `npm ci` | `frontend` | exit 0; 229 пакетів; 12 наявних audit-вразливостей (1 moderate, 9 high, 2 critical); install-scripts попередження для `esbuild` |
| `npm run lint` | `frontend` | exit 0; **0 errors**, 21 наявне warning |
| `npx tsc --noEmit` | `frontend` | exit 0 |
| `npm run build` | `frontend` | exit 0; наявне попередження про chunk > 500 kB |

Секрети, робочі БД, SMTP, AD і реальні облікові записи не відкривалися. Сервери не запускалися. `npm ci` змінює лише `node_modules`, не відстежувані файли.

## 4. Сумісність із фактичним HEAD

### 4.1. Core-міграції

- Локальний `backend/common/src/main/resources/db/changelog/core/` містить **22** SQL-файли; останній — `022-audit-handover-module.sql`.
- Архів містить `023`–`032`; конфлікту номерів немає.
- `db.changelog-master-core.yaml` локально закінчується включенням `022`; потрібно додати 10 include-записів.
- **Розбіжність:** архівні `023`–`032` не мають rollback-блоків, тоді як runbook проєкту вимагає зворотного шляху. Це рішення для #522, не для цього кроку.

### 4.2. Вісім спільних файлів

| Файл | Локальний стан | Потрібний фрагмент з архіву | Стан/рішення | Тест/доказ |
|---|---|---|---|---|
| `backend/common/.../controller/UserController.java` | 57 рядків; `/me/permissions` викликає `permissionsFor(role)` | виклик `permissionsForUser(role, user.getId())` (1 рядок) | `existing`; delta `planned` | diff 1/1; перевірка `/api/users/me/permissions` після #523 |
| `backend/common/.../repository/core/PermissionRepository.java` | 8 рядків; лише `JpaRepository` | native query `equipmentAccess(long userId)` до `users.equipment_access` | `existing`; delta `planned` | diff +3; unit-тест #523 |
| `backend/common/.../service/PermissionCatalog.java` | 223 рядки; 36 кодів, 5 категорій | 4 `Def` з категорією «Обладнання» на початку `DEFINITIONS` | `existing`; delta `planned` | diff +4; очікувано 40 кодів / 6 категорій |
| `backend/common/.../service/PermissionService.java` | 213 рядків; рольові права | `has` → `hasAny`; персональний рівень `WORKER`/`MANAGER`; `permissionsForUser` | `existing`; delta `planned` | diff +25/−8; unit + API #523/#525 |
| `backend/common/.../db.changelog-master-core.yaml` | 67 рядків; ends `022` | 10 include `023`–`032` | `existing`; delta `planned` | diff +31; Liquibase update #522 |
| `frontend/src/App.tsx` | 289 рядків; немає маршруту | import `EquipmentChecks` + route `/equipment-checks` у `Guard` | `existing`; delta `planned` | diff +2; route/E2E #527 |
| `frontend/src/pages/AppSelectorPage.tsx` | 101 рядок; 3 картки | `showEquipment`, картка «Перевірка обладнання», `Wrench` уже імпортований | `existing`; delta `planned` | diff +11/−1; Vitest #527 |
| `frontend/src/pages/admin/AdminPage.tsx` | 761 рядок; 4 вкладки | import `EquipmentAccess`, tab «Доступ до обладнання» для ADMINISTRATOR | `existing`; delta `planned` | diff +3; Vitest/E2E #525 |

Копіювання цих файлів поверх локальних **не виконується**: потрібні лише перелічені фрагменти. Усі вісім цільових шляхів збігаються з архівом.

### 4.3. Цілі `module/`

Усі 32 модульні файли є **новими** для локального HEAD; жодного збігу шляхів немає:

- 8 контролерів → `backend/common/src/main/java/com/superhumans/controller/`
- 10 SQL → `backend/common/src/main/resources/db/changelog/core/`
- 10 TSX → `frontend/src/pages/` (один із них — `admin/EquipmentAccess.tsx`)
- 2 CSS → `frontend/src/pages/`
- 2 PNG → `frontend/src/assets/equipment/`

Перевірені залежності, на які посилається архів:

| Залежність | Локальний стан |
|---|---|
| `spring-boot-starter-mail` | є в `backend/common/pom.xml` |
| `dayjs` | є в `frontend/package.json` (`^1.11.21`) |
| `lucide-react` | є (`^1.27.0`) |
| Axios-клієнт | є `frontend/src/api/client.ts` |
| `frontend/public/superhumans.svg` | є |
| `JavaMailSender` / `jakarta.mail` | є (використовується наявними модулями) |
| `AuthUsers`, `JdbcTemplate`, `coreDataSource` | є в локальному common |

### 4.4. Виявлені розбіжності та ризики (вхід для наступних задач)

| № | Розбіжність | Вплив | Задача/рішення |
|---|---|---|---|
| D1 | `023-equipment-checks.sql` містить реальний довідник: 9 приміщень і 89 позицій обладнання з реальними назвами | Раніше епік забороняв копії реальних довідників; **рішенням власника 2026-12-12 заборону знято**, довідник дозволено використовувати як надано | #522; переносити `023` без знеособлення, не публікувати довідник окремим записом у GitHub |
| D2 | `023`–`032` не мають rollback-блоків | Проєктний runbook вимагає зворотного шляху для міграцій | #522; додати rollback або явно зафіксувати forward-only рішення |
| D3 | `ClinicalSecurityRules` завершується `/api/**` → `hasAnyRole(CLINICAL_ROLES)`; **ADMINISTRATOR входить** до `CLINICAL_ROLES`, AUDITOR/GUEST — ні; окремого equipment-правила немає | URL-ceiling уже пропускає адміністратора й усі робочі ролі; AUDITOR/GUEST лишаються заблокованими | #523: перевірено; окреме правило не потрібне, персональний доступ додатково обмежений `EQUIPMENT_ROLES` |
| D4 | Архівні контролери не емітять канонічні Audit v2 події для 8 записувальних маршрутів і 3 читань | `AuditCoverageGateIntegrationTest` не пройде; немає аудиту змін | #524: механізм готовий; #525 додав `platform.equipment.access.change`; #526 — `platform.equipment.check.create`; #528 — `platform.equipment.check.history.view` (читання); #530 — `platform.equipment.check.correct`; #531 — `platform.equipment.inventory.change`; #532 — `platform.equipment.inventory.retire`; #533 — `platform.equipment.schedule.change`; #534 — `platform.equipment.report.view` (читання); #535 — `platform.equipment.recipients.change`; #536 — `platform.equipment.notifications.preview` (читання); #537 — `platform.equipment.notification.test`; усі 11 дій реалізовано, фінальна звірка #538/#539 |
| D5 | `PermissionCatalog` додає `EQUIPMENT_*` рядками, а не через `PermissionCodes` | Порушує канонічне джерело кодів (#427) | #523; вирішити, чи додавати коди в `PermissionCodes` |
| D6 | Категорія «Обладнання» вставлена на початок `DEFINITIONS` | Змінює порядок категорій у матриці адміністратора | #523; підтвердити бажаний порядок |
| D7 | `EquipmentCorrectionController` та `EquipmentInventoryController` створюють власний `TransactionTemplate` на `coreDataSource` | Не беруть участі в chained `transactionManager`; аудит/outbox у тій самій транзакції потрібно проєктувати окремо | #524 |
| D8 | Архівний `EquipmentJournal.test.tsx` лежить у `frontend/src/pages/`, а не в `frontend/src/test/` | Vitest його підхоплює, але структура відрізняється від більшості тестів | #527/#538: задокументовано; окремі E2E specs живуть у `tests/specs/equipment/` |
| D9 | Локально Node 24 / PG client 18, орієнтир — Node 22 / PG 16 | Можливі відмінності build/runtime; CI та інтеграційні БД мають бути на орієнтирі | #521/#538: PostgreSQL **16.16** перевірено в Docker (integration 327/0/15); Node 24 лишається локальним, CI Node 22 не змінювався |
| D10 | Тестовий лист потребує `SPRING_MAIL_USERNAME`; без нього `POST .../notifications/test` повертає 503 | Реалізовано: модуль стартує без поштових налаштувань, preview працює, ручний тест дає 503 до виклику транспорту | #537: транспортний тест PASS; #538: OFF/ON і Mailpit PASS; реальне отримання — `PENDING MANUAL` |
| D11 | `023` містить `equipment_check.user_id REFERENCES users`; `users.id` — identity bigint, локально сумісно | Перевірити на чистій PG 16 | #522/#538: PG16 PASS; додатково знайдено й виправлено `equipment_item.id` (033) |

### 4.5. Фактичні підсумкові метрики після #538

| Метрика | Зараз | Після інтеграції | Джерело |
|---|---:|---:|---|
| HTTP-операції в `docs/Access-Matrix.md` | 224 | **245** | матриця епіка; перегенерована #537 |
| Каталог прав | 36 кодів / 5 категорій | **40 кодів / 6 категорій** | `PermissionCatalog` |
| Core changesets | 22 | **33** | `023`–`033` |
| Audit v2 дії | 160 | 160 OFF / **171 ON** (11 equipment) | #524/#525/#526/#528/#530/#531/#532/#533/#534/#535/#536/#537/#538 |
| Записувальні equipment-маршрути | 0 | 8 (5 POST + 3 PUT) | #524; журнал/звіт/перегляд — GET, не в реєстрі мутацій; POST `.../notifications/test` — #537 |
| Equipment Playwright | 0 | 14 tests + 1 OFF | `tests/specs/equipment/*`; project 29/29 |
| Backend integration PostgreSQL 16 | 0 | **327/0/15 skipped** | `mvn test -Pintegration-test` #538 |

## 5. План ізоляції

1. Усі зміни — лише в `refs/heads/feature-equipment-checks`; перед кожним комітом повторно перевіряти `git symbolic-ref --quiet HEAD` і `git rev-parse HEAD`. Інший ref / detached HEAD / тег — зупинка без змін.
2. ZIP і розпаковані джерела — поза робочим деревом; ZIP не комітити (вже ignored). Персональні дані/адреси/налаштування підключення не копіювати; реальний довідник обладнання (9 приміщень / 89 позицій) дозволений рішенням власника і переноситься в `023` як надано.
3. Для інтеграційних перевірок — окремі scratch-БД (PostgreSQL 16-сумісні), окремі порти, профіль браузера, поштовий приймач. Не підключатися до спільної core-БД, не використовувати реальні SMTP/AD.
4. Не запускати push/PR/merge/rebase/теги/CI/деплой. Не змінювати інші гілки, hooks, GitHub rules або workflow.
5. **Злиття з `main` — лише за явною вказівкою власника.** До неї `main` не змінюється; функціонал присутній тільки в `refs/heads/feature-equipment-checks`.
6. До реалізації #521 функція не повинна бути доступною з непідтвердженої збірки: перевірка походження — окремий механізм, не прихована кнопка. До того ж етапу модуль не вважається увімкненим.

## 6. Реєстр 7 пунктів README

| Пункт README-UA | Що перевіряється | Задачі | Стан |
|---|---|---|---|
| 1. Сумісна гілка та перенесення `module/` | Відкрита локальна гілка, структура, відсутність конфліктів | #520, #521 + функціональні | #520/#521 PASS; frontend/backend інтеграція #525–#537 PASS; #538 PASS (ON/E2E/OFF); лишилися #539 і ручні кроки |
| 2. Вісім спільних файлів | Точкові фрагменти, без перезапису | #522, #523, #525, #527 | #522 (ON root) + #523 (4 Java) + #525 (AdminPage) + #527 (App/selector/route) PASS |
| 3. Пакування, міграції, локальний запуск, тест журналу | `mvn package`, `npm ci/build/test`, Liquibase | #522, #528, #529, #530, #531, #532, #533, #534, #535, #536, #537, #538 | #522 PASS (fresh/upgrade/restart/OFF на scratch PG); #528 PASS (journal); #529 PASS (A4 print PDF, 9 pages); #530 PASS (revisions/rollback); #531 PASS (inventory/movements/return); #532 PASS (retire/replace); #533 PASS (schedule/history); #534 PASS (report/timeline); #535 PASS (recipients); #536 PASS (preview); #537 PASS (test transport); #538 PASS (PG16 integration, full E2E, OFF) |
| 4. Персональні права, повторний вхід, телефон/планшет/робоче місце | ADMIN access, re-login, responsive | #523, #525, #527, #528, #529, #530, #531, #532, #533, #534, #535, #536, #537, #538 | #523/#525/#527/#528/#529/#530/#531/#532/#533/#534/#535/#536/#537 PASS (API/UI/form/check/journal/print/corrections/inventory/retirements/schedule/report/recipients/preview/manual-send); #538 PASS (mobile 390, tablet 768, desktop 1280, re-login for equipment); AD re-login — `PENDING MANUAL` |
| 5. Транспорт і відправник | `SPRING_MAIL_*`, `Superhumans · Обладнання` | #537, #538, #539 | #537 PASS (тестовий транспорт: одне TO, без CC/BCC, кодоване ім'я, `[Тест]`, UTF-8); #538 PASS (Mailpit прийняв fault + missed); фактичне отримання — `PENDING MANUAL` |
| 6. Несправність і пропуск, два тестові листи | Два типи листів, `[Тест]` | #536, #537, #538 | #537 PASS (mock transport); #538 PASS (Mailpit, по одному TO, нуль CC/BCC); ручне отримання обох листів — `PENDING MANUAL` |
| 7. Графік за Києвом, ручний режим, межі наступного етапу | Europe/Kyiv, лише ручний тест | #533, #535, #536, #537, #538, #539 | #533/#535/#536/#537/#538 PASS (Kyiv schedule, recipients, preview, one confirmed send; фонових запусків/повторів немає); фізичний друк — `PENDING MANUAL` |

## 7. Реєстр 86 файлів

Стани: `planned` — файл ще не перенесено; `existing` — шлях уже є в HEAD, зміна ще не внесена. Колонка «Коміт» заповнюється після відповідного локального коміту.

| № | Джерело в архіві | Ціль у проєкті | Issue | Призначення | Стан | Зміна поведінки | Тест/доказ | Відхилення | Коміт |
|---:|---|---|---|---|---|---|---|---|---|
| 1 | `README-UA.md` | `docs/Equipment-Checks-Implementation-UA.md` | #520/#538/#539 | Інструкція інтеграції | `planned` (джерело використано для цього реєстру) | — | цей документ | — | — |
| 2 | `module/.../EquipmentAccessController.java` | `backend/common/.../controller/EquipmentAccessController.java` | #525 | ADMIN: перегляд/зміна персонального рівня | `added` (thin adapter + service) | GET/PUT access; audit + history | `EquipmentAccessIntegrationTest` 2/2 | D3 verified, D4 action integrated | EQ-06 |
| 3 | `module/.../EquipmentCheckController.java` | `backend/common/.../controller/EquipmentCheckController.java` | #526/#528 | Каталог, створення перевірки, журнал | `added` | GET catalog/journal, POST snapshot+audit | `EquipmentCheckIntegrationTest` 7/7 | D3 verified, D4 action integrated | EQ-07, EQ-09 |
| 4 | `module/.../EquipmentCorrectionController.java` | `backend/common/.../controller/EquipmentCorrectionController.java` | #530 | Виправлення з ревізіями | `added` | GET/POST corrections; same-tx audit | `EquipmentCorrectionIntegrationTest` 3/3 | D4 integrated, D7 resolved as append-only | EQ-11 |
| 5 | `module/.../EquipmentInventoryController.java` | `backend/common/.../controller/EquipmentInventoryController.java` | #531/#532 | Обладнання, переміщення, повернення, списання | `added` | GET inventory/movements/retirements, POST change/retirements | `EquipmentInventoryIntegrationTest` 4/4 + `EquipmentRetirementIntegrationTest` 4/4 | D4 integrated, D7 resolved by append-only history | EQ-12, EQ-13 |
| 6 | `module/.../EquipmentNotificationPreviewController.java` | `backend/common/.../controller/EquipmentNotificationPreviewController.java` | #536/#537 | Попередній перегляд і ручний тест листа | `added` (preview #536; POST test #537) | GET preview + recommended view audit; POST test re-matches the letter and audits the outcome | `EquipmentNotificationPreviewIntegrationTest` 2/2 + `EquipmentNotificationTestIntegrationTest` 3/3 + `EquipmentNotificationMailConfigIntegrationTest` 1/1 | D10 resolved (503 без відправника); фактичне отримання — pending manual | EQ-17, EQ-18 |
| 7 | `module/.../EquipmentRecipientsController.java` | `backend/common/.../controller/EquipmentRecipientsController.java` | #535 | Окремі списки отримувачів | `added` | GET/PUT recipients, field-specific 400 | `EquipmentRecipientsIntegrationTest` 2/2 | D4 integrated | EQ-16 |
| 8 | `module/.../EquipmentReportController.java` | `backend/common/.../controller/EquipmentReportController.java` | #534 | Звіт керівника та timeline | `added` | GET report/timeline + recommended view audit | `EquipmentReportIntegrationTest` 2/2 | D3 verified | EQ-15 |
| 9 | `module/.../EquipmentScheduleController.java` | `backend/common/.../controller/EquipmentScheduleController.java` | #533 | Графік за Києвом | `added` | GET schedule/preview, PUT revisioned settings | `EquipmentScheduleIntegrationTest` 1/1 | D4 integrated | EQ-14 |
| 10 | `module/.../023-equipment-checks.sql` | `backend/common/.../db/changelog/core/023-equipment-checks.sql` | #522/#526 | Базові таблиці перевірок + реальний довідник | `added` | нові таблиці; seed 9 приміщень / 89 позицій як надано | Liquibase #522 | D1 (дозволено власником) | EQ-03 |
| 11 | `module/.../024-equipment-permissions.sql` | `backend/common/.../db/changelog/core/024-equipment-permissions.sql` | #522 | Права CHECK/HISTORY | `added` | 2 permission rows | #522 | D2 | EQ-03 |
| 12 | `module/.../025-equipment-inventory.sql` | `backend/common/.../db/changelog/core/025-equipment-inventory.sql` | #522/#531 | Sequence, історія переміщень, MANAGE | `added` | нові об'єкти | #522/#531 | D2 | EQ-03 |
| 13 | `module/.../026-equipment-returns.sql` | `backend/common/.../db/changelog/core/026-equipment-returns.sql` | #522/#531 | Повернення/реверс | `added` | reversal_of + index | #522/#531 | D2 | EQ-03 |
| 14 | `module/.../027-equipment-retirements.sql` | `backend/common/.../db/changelog/core/027-equipment-retirements.sql` | #522/#532 | Виведення з експлуатації | `added` | active + retirement | #522/#532 | D2 | EQ-03 |
| 15 | `module/.../028-equipment-corrections.sql` | `backend/common/.../db/changelog/core/028-equipment-corrections.sql` | #522/#530 | Ревізії та CORRECT | `added` | corrected_items/revision | #522/#530 | D2 | EQ-03 |
| 16 | `module/.../029-equipment-schedule.sql` | `backend/common/.../db/changelog/core/029-equipment-schedule.sql` | #522/#533 | Графік | `added` | singleton schedule | #522/#533 | D2 | EQ-03 |
| 17 | `module/.../030-equipment-weekdays.sql` | `backend/common/.../db/changelog/core/030-equipment-weekdays.sql` | #522/#533 | Дні тижня та історія | `added` | check/reminder days | #522/#533 | D2 | EQ-03 |
| 18 | `module/.../031-equipment-recipients.sql` | `backend/common/.../db/changelog/core/031-equipment-recipients.sql` | #522/#535 | Отримувачі | `added` | fault/missed recipients | #522/#535 | D2 | EQ-03 |
| 19 | `module/.../032-equipment-user-access.sql` | `backend/common/.../db/changelog/core/032-equipment-user-access.sql` | #522 | Персональний доступ | `added` | users columns + change log | #522 | D2, D11 | EQ-03 |
| 20 | `module/.../EquipmentChecks.tsx` | `frontend/src/pages/EquipmentChecks.tsx` | #527–#534 | Головна сторінка/навігація | `added` | route UI + check/journal/inventory/schedule/report tabs | `EquipmentChecks.test` 8/8 | D8 avoided | EQ-08, EQ-09, EQ-14, EQ-15 |
| 21 | `module/.../EquipmentCorrection.tsx` | `frontend/src/pages/EquipmentCorrection.tsx` | #530 | Форма виправлення | `added` | history for readers, editor with reason, 409 refresh | `EquipmentCorrection.test` 7/7 | — | EQ-11 |
| 22 | `module/.../EquipmentInventory.tsx` | `frontend/src/pages/EquipmentInventory.tsx` | #531/#532 | Обладнання та списання | `added` | room list, add/move/replace/retire forms, movement and retirement histories, latest-only return, 409 reload | `EquipmentInventory.test` 9/9 | — | EQ-12, EQ-13 |
| 23 | `module/.../EquipmentJournal.test.tsx` | `frontend/src/pages/EquipmentJournal.test.tsx` | #528/#529/#538 | Тест журналу/друку | `added` (журнал + друк) | groups, selection, stale, retry, revision, selected/period print, afterprint, resource failure | `EquipmentJournal.test` 7/7 | D8 | EQ-09, EQ-10 |
| 24 | `module/.../EquipmentNotificationPreview.tsx` | `frontend/src/pages/EquipmentNotificationPreview.tsx` | #536/#537 | Перегляд листів/тест | `added` (preview + one confirmed send) | date/recipients, fault letters, one missed letter, stale/error/retry, explicit address + confirmation, 400/409/502/503, no persisted address | `EquipmentNotificationPreview.test` 9/9 | D10 pending actual receipt only | EQ-17, EQ-18 |
| 25 | `module/.../EquipmentPrintSheet.tsx` | `frontend/src/pages/EquipmentPrintSheet.tsx` | #529 | Друк ЗП-СОП-14-14/05 | `added` | provided PNGs, spare rows, compact `paper-long`, signature | `EquipmentPrintSheet.test` 10/10; PDF 9 pages | — | EQ-10 |
| 26 | `module/.../EquipmentRecipients.tsx` | `frontend/src/pages/EquipmentRecipients.tsx` | #535 | UI отримувачів | `added` | two textareas, hints, field errors, 409 reload, unchanged lock | `EquipmentRecipients.test` 4/4 | — | EQ-16 |
| 27 | `module/.../EquipmentReport.tsx` | `frontend/src/pages/EquipmentReport.tsx` | #534 | Звіт/timeline | `added` | four totals, filters, plan groups, dayjs state chart, per-ID timeline | `EquipmentReport.test` 5/5 | — | EQ-15 |
| 28 | `module/.../EquipmentSchedule.tsx` | `frontend/src/pages/EquipmentSchedule.tsx` | #533/#535/#536/#537 | Графік | `added` (recipients #535, preview #536, send #537) | saved/draft Kyiv dates, MANAGE editor, 409 reload, auto-mail off, children reset on change | `EquipmentSchedule.test` 5/5 | — | EQ-14, EQ-16, EQ-17, EQ-18 |
| 29 | `module/.../EquipmentAccess.tsx` | `frontend/src/pages/admin/EquipmentAccess.tsx` | #525 | Адмін-вкладка доступу | `added` | personal access UI (native select) | `EquipmentAccess.test` 4/4; AdminPage 2/2 | D8 not used | EQ-06 |
| 30 | `module/.../equipment-checks.css` | `frontend/src/pages/equipment-checks.css` | #527/#528 | Стилі модуля | `added` | scoped `.equipment` styles, journal room/signature, 44px touch, 700px breakpoint | build/lint; responsive E2E #538 | — | EQ-08, EQ-09 |
| 31 | `module/.../equipment-print.css` | `frontend/src/pages/equipment-print.css` | #529 | Друк | `added` | named A4 page, print-set isolation, paper/signature, compact mode | CSS contract test; PDF 9 pages | — | EQ-10 |
| 32 | `module/.../print-contacts.png` | `frontend/src/assets/equipment/print-contacts.png` | #529 | Контакти у бланку | `added` | 334x83 PNG як надано | image render (PDF) | — | EQ-10 |
| 33 | `module/.../print-heading.png` | `frontend/src/assets/equipment/print-heading.png` | #529 | Шапка бланка | `added` | 279x56 PNG як надано | image render (PDF) | — | EQ-10 |
| 34 | `shared/.../UserController.java` | same | #523 | Персональні права в `/me/permissions` | `changed` | `permissionsForUser(role,id)` | #523 unit + integration | — | EQ-04 |
| 35 | `shared/.../PermissionRepository.java` | same | #523 | Запит `equipment_access` | `changed` | Optional query for active user | #523 unit + integration | — | EQ-04 |
| 36 | `shared/.../PermissionCatalog.java` | same | #523 | 4 нові коди | `changed` | 36→40, 6 категорій; без default grants | #523 unit + integration | D5 resolved (`PermissionCodes`); D6 preserved order | EQ-04 |
| 37 | `shared/.../PermissionService.java` | same | #523/#525 | Персональні права | `changed` | `has`/`hasAny`/`permissionsForUser`; gate-aware; no role cache | #523 unit + integration | — | EQ-04 |
| 38 | `shared/.../db.changelog-master-core.yaml` | same | #522 | 10 include | `implemented in ON root` | base master unchanged; equipment root includes 023–032 | #522 DB verification | deviation: separate ON root instead of editing base | EQ-03 |
| 39 | `shared/frontend/src/App.tsx` | same | #527 | Маршрут модуля | `changed` | ON-only lazy route + Guard; OFF redirect | direct URL/E2E #538 | — | EQ-08 |
| 40 | `shared/frontend/src/pages/AppSelectorPage.tsx` | same | #527 | Картка модуля | `changed` | capability card + `hasNoModules` | AppSelectorPage tests | — | EQ-08 |
| 41 | `shared/frontend/src/pages/admin/AdminPage.tsx` | same | #525 | Вкладка доступу | `changed` | +tab + lazy ON-only chunk | AdminPage 2/2; OFF build без chunk | — | EQ-06 |
| 42 | new: журнал (не було окремим файлом в архіві) | `frontend/src/pages/EquipmentJournal.tsx` | #528/#529 | Журнал перевірок | `added` | Kyiv-day filters, grouped rooms, selector by UUID, print set and print scope | `EquipmentJournal.test` 7/7 | — | EQ-09, EQ-10 |
| 43 | new: типізована межа листів | `frontend/src/equipment/checkSheet.ts` | #528–#530 | Парсер листа | `added` | `items` JSON→typed, UUID/time/revision validation, grouping, selection by UUID | `checkSheet.test` 18/18 | — | EQ-09 |
| 44 | new: правила паперового бланка | `frontend/src/equipment/printSheet.ts` | #529 | Резервні рядки | `added` | 4/6 numbered, 6/7 unnumbered, extra/other zero, 20+ compact | `EquipmentPrintSheet.test` 10/10 | — | EQ-10 |
| 45 | new: тест бланка | `frontend/src/pages/EquipmentPrintSheet.test.tsx` | #529 | Тест ЗП-СОП-14-14/05 | `added` | rows, checks, signature, 19/20/22/60, CSS contract | `EquipmentPrintSheet.test` 10/10 | — | EQ-10 |
| 46 | new: сервіс виправлень (не було окремим файлом в архіві) | `backend/common/src/main/java/com/superhumans/equipment/EquipmentCorrectionService.java` | #530 | Append-only корекції | `added` | row lock, replay, revision, one item, same-tx audit | `EquipmentCorrectionIntegrationTest` 3/3 | — | EQ-11 |
| 47 | new: інтеграційний тест корекцій | `backend/icu-chart/src/test/java/com/superhumans/integration/EquipmentCorrectionIntegrationTest.java` | #530 | Тест ревізій/відкату | `added` | accumulate, replay, 409 race, validation, trigger rollback | 3/3 | — | EQ-11 |
| 48 | new: тест редактора корекцій | `frontend/src/pages/EquipmentCorrection.test.tsx` | #530 | Тест UI корекцій | `added` | payload, unchanged, double submit, 409, history, malformed | 7/7 | — | EQ-11 |
| 49 | new: сервіс інвентаризації (не було окремим файлом в архіві) | `backend/common/src/main/java/com/superhumans/equipment/EquipmentInventoryService.java` | #531 | Add/move/return | `added` | advisory lock, replay, item lock, latest return, same-tx audit | `EquipmentInventoryIntegrationTest` 4/4 | — | EQ-12 |
| 50 | new: інтеграційний тест інвентаризації | `backend/icu-chart/src/test/java/com/superhumans/integration/EquipmentInventoryIntegrationTest.java` | #531 | Тест ланцюжка/відкату | `added` | empty room, same names, A→B→C, replay, 409 race, trigger rollback | 4/4 | — | EQ-12 |
| 51 | new: тест UI інвентаризації | `frontend/src/pages/EquipmentInventory.test.tsx` | #531/#532 | Тест add/move/return/retire | `added` | forms, payloads, search, canReturn, replace/retire, 409, double submit | 9/9 | — | EQ-12, EQ-13 |
| 52 | new: типізована межа інвентаризації | `frontend/src/equipment/inventory.ts` | #531/#532 | Парсер рядків/історії | `added` | inventory/movements/retirements validation, room/item views, search | `inventory.test` 26/26 | — | EQ-12, EQ-13 |
| 53 | new: тест типізованої межі | `frontend/src/equipment/inventory.test.ts` | #531/#532 | Тест парсера/пошуку | `added` | empty rooms, same IDs, malformed, movements/retirements filter | 26/26 | — | EQ-12, EQ-13 |
| 54 | shared audit allowlist | `backend/common/src/main/java/com/superhumans/audit/AuditEvent.java` | #531 | `roomId` у safe values | `changed` | numeric room transition is auditable | `EquipmentInventoryIntegrationTest` audit counts | — | EQ-12 |
| 55 | new: інтеграційний тест виведення/заміни | `backend/icu-chart/src/test/java/com/superhumans/integration/EquipmentRetirementIntegrationTest.java` | #532 | Тест retire/replace | `added` | no-replacement, replay, same-name replacement, races, trigger rollback, historical checks | 4/4 | — | EQ-13 |
| 56 | new: сервіс графіка (не було окремим файлом в архіві) | `backend/common/src/main/java/com/superhumans/equipment/EquipmentScheduleService.java` | #533 | Kyiv schedule | `added` | injected clock, pure preview, revisioned update, day history, audit | unit 6/6 + integration 1/1 | — | EQ-14 |
| 57 | new: керований годинник | `backend/common/src/main/java/com/superhumans/config/ClockConfig.java` | #533 | `Clock` bean | `added` | one application clock for schedule | schedule tests | — | EQ-14 |
| 58 | new: unit-тест розрахунку | `backend/common/src/test/java/com/superhumans/equipment/EquipmentScheduleServiceTest.java` | #533 | Fixed-clock cases | `added` | Monday/Tuesday boundary, effective, DST, 00:00/23:59 | 6/6 | — | EQ-14 |
| 59 | new: тест UI-графіка | `frontend/src/pages/EquipmentSchedule.test.tsx` | #533 | Schedule UI | `added` | read-only/editor, preview, 409, stale, retry | 5/5 | — | EQ-14 |
| 60 | new: типізована межа графіка | `frontend/src/equipment/schedule.ts` | #533 | Parser/format | `added` | days/time/ISO/offset validation, Kyiv formatter, weekdays | `schedule.test` 13/13 | — | EQ-14 |
| 61 | new: тест межі графіка | `frontend/src/equipment/schedule.test.ts` | #533 | Parser/format tests | `added` | invalid days/time/dates, Kyiv offsets, weekday names | 13/13 | — | EQ-14 |
| 62 | new: сервіс звіту (не було окремим файлом в архіві) | `backend/common/src/main/java/com/superhumans/equipment/EquipmentReportService.java` | #534 | Report slices | `added` | one observations pass, fault transitions, plan SQL with clock | `EquipmentReportIntegrationTest` 2/2 | — | EQ-15 |
| 63 | new: інтеграційний тест звіту | `backend/icu-chart/src/test/java/com/superhumans/integration/EquipmentReportIntegrationTest.java` | #534 | SQL report/timeline | `added` | state slices, corrections/moves, plan days/late/today, permissions | 2/2 | — | EQ-15 |
| 64 | new: тест UI звіту | `frontend/src/pages/EquipmentReport.test.tsx` | #534 | Report UI | `added` | 1/3/1/2, filters, timeline once, stale, plan labels | 5/5 | — | EQ-15 |
| 65 | new: типізована межа звіту | `frontend/src/equipment/report.ts` | #534 | Parser/filter/totals | `added` | items/plans/timeline validation, four filters, totals, groups | `report.test` 14/14 | — | EQ-15 |
| 66 | new: тест межі звіту | `frontend/src/equipment/report.test.ts` | #534 | Control calculations | `added` | 1/3/1/2, retired faults, filters/search, statuses | 14/14 | — | EQ-15 |
| 67 | new: сервіс отримувачів (не було окремим файлом в архіві) | `backend/common/src/main/java/com/superhumans/equipment/EquipmentRecipientsService.java` | #535 | Normalization/revision | `added` | split/trim, Jakarta Mail, dedup, separate revision, audit | `EquipmentRecipientsIntegrationTest` 2/2 | — | EQ-16 |
| 68 | new: інтеграційний тест отримувачів | `backend/icu-chart/src/test/java/com/superhumans/integration/EquipmentRecipientsIntegrationTest.java` | #535 | Recipients API | `added` | CRLF/dups/clear/field 400/409/concurrency/parallel schedule/no addresses in audit | 2/2 | — | EQ-16 |
| 69 | new: тест UI отримувачів | `frontend/src/pages/EquipmentRecipients.test.tsx` | #535 | Recipients UI | `added` | payload, field error, 409 reload, clear, load retry | 4/4 | — | EQ-16 |
| 70 | new: сервіс перегляду (не було окремим файлом в архіві) | `backend/common/src/main/java/com/superhumans/equipment/EquipmentNotificationService.java` | #536 | Preview calculation | `added` | fault transitions, one missed letter, effective gate | `EquipmentNotificationPreviewIntegrationTest` 2/2 | — | EQ-17 |
| 71 | new: інтеграційний тест перегляду | `backend/icu-chart/src/test/java/com/superhumans/integration/EquipmentNotificationPreviewIntegrationTest.java` | #536 | Preview SQL | `added` | first false/repeat/recovery/correction/move, boundaries, all rooms | 2/2 | — | EQ-17 |
| 72 | new: тест UI перегляду | `frontend/src/pages/EquipmentNotificationPreview.test.tsx` | #536 | Preview UI | `added` | letters, empty/missed/all-checked, stale, error, date | 5/5 | — | EQ-17 |
| 73 | new: сервіс ручного листа (не було окремим файлом в архіві) | `backend/common/src/main/java/com/superhumans/equipment/EquipmentNotificationMailService.java` + `MailNotConfiguredException.java` + `MailDeliveryException.java` | #537 | One confirmed test send | `added` | exactly one TO, no CC/BCC, encoded `Superhumans · Обладнання`, `[Тест]`, UTF-8; sender from `SPRING_MAIL_USERNAME`; 503/502 | `EquipmentNotificationMailServiceTest` 4/4 | real SMTP receipt — pending manual | EQ-18 |
| 74 | new: сервіс повторної звірки листа (не було окремим файлом в архіві) | `backend/common/src/main/java/com/superhumans/equipment/EquipmentNotificationTestService.java` | #537 | Server-side letter re-match + audit | `added` | recalculates preview for `day`, sends only the exact current fault/missed letter or 409; audit contains day/outcome, no address/text | `EquipmentNotificationTestIntegrationTest` 3/3 | — | EQ-18 |
| 75 | new: unit-тест транспорту | `backend/common/src/test/java/com/superhumans/equipment/EquipmentNotificationMailServiceTest.java` | #537 | MIME contract | `added` | recipient/copies/display name/subject/body; invalid address; missing sender; transport failure | 4/4 | — | EQ-18 |
| 76 | new: інтеграційний тест ручного листа | `backend/icu-chart/src/test/java/com/superhumans/integration/EquipmentNotificationTestIntegrationTest.java` + `AbstractEquipmentNotificationIntegrationTest.java` | #537 | Confirmed send API | `added` | both letter kinds; 400/403/409; 502 audit; schedule save never sends; no PII in audit | 3/3 | — | EQ-18 |
| 77 | new: тест старту без пошти | `backend/icu-chart/src/test/java/com/superhumans/integration/EquipmentNotificationMailConfigIntegrationTest.java` | #537 | No-settings startup | `added` | context starts, preview 200, confirmed send 503 before transport, failure audit | 1/1 | actual SMTP receipt — pending manual | EQ-18 |
| 78 | new: E2E-помічник обладнання | `tests/helpers/equipment.ts` | #538 | API/context/evidence helper | `added` | login, build SHA, contexts, catalog/history/inventory, Mailpit | used by 14 tests | — | EQ-19 |
| 79 | new: E2E доступу | `tests/specs/equipment/equipment-access.spec.ts` | #538 | WORKER/MANAGER/no access | `added` | tabs, re-login, role grant, direct URL | 3/3 | — | EQ-19 |
| 80 | new: E2E перевірок | `tests/specs/equipment/equipment-checks.spec.ts` | #538 | Mobile/tablet/desktop | `added` | weekly fault, catalog change, retry UUID, correction/conflict/history/print | 3/3 | — | EQ-19 |
| 81 | new: E2E інвентаризації/звіту | `tests/specs/equipment/equipment-inventory-report.spec.ts` | #538 | Inventory/report | `added` | add/move/return/replace/retire, stable IDs, historical room, report/timeline | 3/3 | — | EQ-19 |
| 82 | new: E2E графіка/листів | `tests/specs/equipment/equipment-schedule-notifications.spec.ts` | #538 | Schedule/recipients/mail | `added` | separate editors, no sends on save, two test letters, Mailpit TO/CC/BCC | 3/3 | actual recipient receipt — pending manual | EQ-19 |
| 83 | new: E2E матриці API | `tests/specs/equipment/equipment-api-contract.spec.ts` | #538 | 21 operations/permissions | `added` | admin/manager/worker/no-access, denial without mutation, audit | 2/2 | — | EQ-19 |
| 84 | new: OFF-конфіг і тест | `tests/equipment-off.config.ts` + `tests/specs/equipment-off/equipment-off.spec.ts` | #538 | OFF mode | `added` | 404 routes, no permissions/card/tab, no mail effects | 1/1 | — | EQ-19 |
| 85 | shared: Playwright project | `tests/playwright.config.ts` | #538 | `equipment-chromium` | `changed` | serial equipment project, setup dependency | 29/29 project | — | EQ-19 |
| 86 | shared: slice-safe build filter | `backend/common/src/main/java/com/superhumans/equipment/EquipmentBuildFilter.java` | #538 | Optional gate | `changed` | `ObjectProvider<EquipmentFeatureGate>` fallback to provenance; `@WebMvcTest` slices no longer fail | full `mvn verify` 1635/0 | — | EQ-19 |

## 8. Реєстр 11 міграцій

| Міграція | Об'єкти | Залежність/ризик | Issue | Стан |
|---|---|---|---|---|
| `023-equipment-checks.sql` | `equipment_room`, `equipment_item`, `equipment_check`, індекс; seed 9 приміщень / 89 позицій з реальними назвами | **D1 вирішено власником 2026-12-12:** довідник дозволено, використовувати як надано | #522/#526 | `added` |
| `024-equipment-permissions.sql` | CHECK, HISTORY | — | #522 | `added` |
| `025-equipment-inventory.sql` | sequence, `equipment_inventory_change`, MANAGE | — | #522/#531 | `added` |
| `026-equipment-returns.sql` | `reversal_of`, history index | — | #522/#531 | `added` |
| `027-equipment-retirements.sql` | `equipment_item.active`, `equipment_retirement` | — | #522/#532 | `added` |
| `028-equipment-corrections.sql` | `corrected_items`, `revision`, `equipment_check_correction`, CORRECT | — | #522/#530 | `added` |
| `029-equipment-schedule.sql` | `equipment_check_schedule`, default 09:00 | — | #522/#533 | `added` |
| `030-equipment-weekdays.sql` | `check_day`, `reminder_day`, `equipment_check_day_history` | — | #522/#533 | `added` |
| `031-equipment-recipients.sql` | `fault_recipients`, `missed_recipients`, `recipients_revision` | — | #522/#535 | `added` |
| `032-equipment-user-access.sql` | `users.equipment_access`, `equipment_access_revision`, `equipment_access_change` | `users` identity bigint | #522 | `added` |
| `033-equipment-item-identity.sql` | `equipment_item.id` → `GENERATED BY DEFAULT AS IDENTITY`; стара `nextval`-послідовність видалена; `setval(MAX(id))` | Tripwire на чистій PG16; forward-only для вже застосованого 025 | #538 | `added` |

`023`–`032` — без rollback-блоків (D2); `033` має rollback. #538 повторно перевірив на PostgreSQL **16.16** (Docker): чисте ON-встановлення, identity `equipment_item`, ON-оновлення, повторний старт, OFF-режим без equipment-таблиць. Rollback робочої схеми не виконувався; відновлення — нова чиста БД/шаблон.

## 9. Реєстр 21 операції

| # | Метод і шлях | Доступ (без префікса `EQUIPMENT_`) | Контролер | Issue | Стан |
|---:|---|---|---|---|---|
| 1 | `GET /api/equipment-checks/access` | ADMINISTRATOR | Access | #525 | `implemented` |
| 2 | `PUT /api/equipment-checks/access/{id}` | ADMINISTRATOR | Access | #525 | `implemented` (+ Audit v2) |
| 3 | `GET /api/equipment-checks/catalog` | CHECK або HISTORY | Check | #526 | `implemented` |
| 4 | `POST /api/equipment-checks` | CHECK або HISTORY | Check | #526 | `implemented` (+ Audit v2) |
| 5 | `GET /api/equipment-checks` | HISTORY | Check | #528 | `implemented` |
| 6 | `GET /api/equipment-checks/{checkId}/corrections` | HISTORY | Correction | #530 | `implemented` |
| 7 | `POST /api/equipment-checks/{checkId}/corrections` | HISTORY + CORRECT | Correction | #530 | `implemented` (+ Audit v2) |
| 8 | `GET /api/equipment-checks/inventory` | MANAGE | Inventory | #531 | `implemented` |
| 9 | `GET /api/equipment-checks/inventory/movements` | MANAGE | Inventory | #531 | `implemented` |
| 10 | `POST /api/equipment-checks/inventory` | MANAGE | Inventory | #531 | `implemented` (+ Audit v2) |
| 11 | `GET /api/equipment-checks/inventory/retirements` | MANAGE | Inventory | #532 | `implemented` |
| 12 | `POST /api/equipment-checks/inventory/retirements` | MANAGE | Inventory | #532 | `implemented` (+ Audit v2) |
| 13 | `GET /api/equipment-checks/schedule` | CHECK, HISTORY або MANAGE | Schedule | #533 | `implemented` |
| 14 | `GET /api/equipment-checks/schedule/preview` | MANAGE | Schedule | #533 | `implemented` |
| 15 | `PUT /api/equipment-checks/schedule` | MANAGE | Schedule | #533 | `implemented` (+ Audit v2) |
| 16 | `GET /api/equipment-checks/report` | HISTORY | Report | #534 | `implemented` (+ recommended view) |
| 17 | `GET /api/equipment-checks/report/{item}/timeline` | HISTORY | Report | #534 | `implemented` (+ recommended view) |
| 18 | `GET /api/equipment-checks/schedule/recipients` | MANAGE | Recipients | #535 | `implemented` |
| 19 | `PUT /api/equipment-checks/schedule/recipients` | MANAGE | Recipients | #535 | `implemented` (+ Audit v2) |
| 20 | `GET /api/equipment-checks/schedule/notifications` | MANAGE | NotificationPreview | #536 | `implemented` (+ recommended view) |
| 21 | `POST /api/equipment-checks/schedule/notifications/test` | MANAGE | NotificationPreview | #537 | `implemented` (+ Audit v2, one confirmed letter) |

Розподіл: 13 GET, 5 POST, 3 PUT. Фактичний артефакт `docs/Access-Matrix.md`: **245** операцій. Записувальних маршрутів для Audit v2: **8** (№2, 4, 7, 10, 12, 15, 19, 21).

## 10. Журнал виконання #520

**Змінені файли:** лише `docs/Equipment-Checks-Implementation-UA.md` (новий). Код, міграції, shared-файли, архів і БД не змінювалися.

**Рішення:**

- Гілка перевірена як `refs/heads/feature-equipment-checks` зі стартовим SHA `35fd4dad`; жоден інший ref не змінювався.
- Архів звірено за SHA-256 і повним інвентарем 41/41; розпаковано поза робочим деревом.
- Виконано лише baseline-перевірки HEAD; архівний код не компілювався й не копіювався.
- Виявлені розбіжності D1–D11 внесені в реєстр. **D1 вирішено власником 2026-12-12:** реальний довідник дозволено і використовується як надано. D2–D11 залишаються відкритими для відповідних задач.

**Команди перевірки:** `git symbolic-ref`, `git rev-parse`, `git status --short --branch`, `git for-each-ref`, `Get-FileHash`, `Expand-Archive`, `mvn compile`, `npm ci`, `npm run lint`, `npx tsc --noEmit`, `npm run build`.

**Результати:** див. розділи 1–3. Пропуски: ручні перевірки SMTP/AD, реальні тестові облікові записи, повний E2E, інтеграційні тести на PostgreSQL — не виконувалися (наступні задачі).

**Відхилення:** D1 вирішено власником (реальний довідник дозволено); D2–D11 у розділі 4.4 залишаються відкритими. Незавершені перевірки залишаються відкритими.

**Commit:** `14908534` — реєстр EQ-01; `06ac9b81` — SHA і знеособлений підсумок; `d3230052` — рішення власника 2026-12-12 (реальний довідник, branch-only, merge-only-on-instruction). Код модуля в цих комітах відсутній.

**Знеособлений підсумок для епіка #519:** локальну гілку й HEAD перевірено; архів збігається за SHA-256; інвентар 41/41; baseline `mvn compile`, `npm ci`, lint, tsc і build успішні; виявлено 11 розбіжностей; D1 (реальний довідник) вирішено власником — довідник дозволено; D3 знято — URL-ceiling уже включає ADMINISTRATOR і не включає AUDITOR/GUEST; відсутні rollback, Audit v2 та інші пункти залишаються для наступних задач; `main` не змінюється без явної вказівки власника.

## 11. EQ-02 (#521) — ізоляція за точним ref

**Статус:** PASS локально. Функціонал доступний лише в `refs/heads/feature-equipment-checks`; `main`, інші ref-и, detached HEAD, тег, схожа назва, відсутній git, інший SHA або чужий корінь → OFF. Перемикання гілок для перевірки не виконувалося (заборонено); OFF перевірено синтетичними ref-ами та збіркою без git.

### Механізм

| Шар | Файл/механізм | Поведінка |
|---|---|---|
| Backend metadata | `backend/common/pom.xml` (antrun 3.1.0, phase `process-classes`) | щоразу видаляє старий `target/classes/equipment-provenance.properties`, виконує `git symbolic-ref/rev-parse` у корені репозиторію, пише `enabled/branch/sha/root`; жоден маркер не комітиться |
| Backend decision | `EquipmentProvenance` | перевіряє metadata + **живий** git: точний ref, той самий SHA, той самий корінь, наявність sentinels; одна кешована рішення на процес |
| Backend gate | `EquipmentFeatureGate` | єдине джерело `enabled()/buildSha()` для Spring, Liquibase, прав, читань і маршрутів |
| Routes | `EquipmentEnabledCondition` | майбутні equipment-контролери реєструються лише за ON; жодного адмін-винятку |
| Migrations | `CoreDatabaseConfig` + `db.changelog-master-core-equipment.yaml` | OFF → базовий master до 022; ON → equipment-root (поки що include базового master; 023–032 додаються в #522) |
| Mixed builds | `EquipmentBuildFilter` | для `/api/equipment-checks/**` вимагає `X-Equipment-Build-Sha` == build SHA; інакше 409; перевірка діє для всіх ролей |
| Frontend metadata | `frontend/build/git-provenance.ts`, `vite.config.ts` | Vite читає той самий git-ref, очищає `node_modules/.cache/supercare-equipment-provenance.json`, пише новий marker |
| Frontend constants | `src/equipment/provenance.ts`, `featureGate.ts` | `__EQUIPMENT_ENABLED__`/`__EQUIPMENT_BUILD_SHA__` — compile-time; браузер/URL/localStorage/env не вмикають |
| Frontend client | `src/api/client.ts` | для `'/equipment-checks'` додає `X-Equipment-Build-Sha` лише за ON; змішані збірки відхиляються |
| Guard для UI | `equipmentAccess()` | майбутні картка/маршрут/вкладка/стилі перевіряють константу; статичні imports не повинні потрапляти в OFF-бандл |

Публічного endpoint для керування станом немає. `main` не змінюється без явної вказівки власника; механізм не залежить від ролі.

### Докази ON/OFF

| Сценарій | Результат | Доказ |
|---|---|---|
| Точний ref + той самий SHA + корінь | **ON** | backend metadata `enabled=true`, live git збігається; Vite metadata `enabled=true`; `X-Equipment-Build-Sha` присутній у `dist` |
| `main`, схожа назва, тег/detached, відсутній git | **OFF** | Java 4 + TS 7 unit-тестів; фактична Vite-збірка без git: metadata `enabled=false`, заголовка немає |
| Інший SHA | **OFF** | `EquipmentProvenanceTest`, `provenance.test.ts` (`LIVE_SHA_MISMATCH`) |
| Інший корінь / відсутні sentinels | **OFF** | `ROOT_MISMATCH` у Java/TS тестах |
| Повторна збірка після OFF | marker перезаписується | antrun delete/echo; Vite `rmSync` перед записом; ON-білд після OFF знову дав `enabled=true` |
| Backend OFF і БД | базовий master до 022 | `CoreDatabaseConfigTest`: OFF → `db.changelog-master-core.yaml`; ON → equipment-root |
| Змішаний frontend/backend | 409 | `EquipmentBuildFilterTest`; ON-бандл містить header, OFF — ні |
| Адміністратор | не обходить | фільтр застосовується до всіх ролей; route condition не має role-винятку |

### Команди та результати

- `mvn -pl common test` — **282/0** (17 LDAP-gated skips), включно з `EquipmentProvenanceTest` 4/4, `EquipmentBuildFilterTest` 2/2, `CoreDatabaseConfigTest` 1/1.
- `mvn -pl app -am clean package -DskipTests` — BUILD SUCCESS; у `app-1.0.0.jar` є `equipment-provenance.properties`, `db.changelog-master-core-equipment.yaml` і класи гейта.
- `npm run build` на гілці — success; metadata `enabled=true`, header у бандлі. `npx vitest run` — **146 файлів / 1271 тест**, lint 0 errors (21 baseline warning), `tsc` clean.
- OFF-збірка: `node node_modules/vite/bin/vite.js build --outDir dist-off --emptyOutDir` з `PATH` без Git — success; metadata `enabled=false`, header відсутній; після цього ON-збірка відновлена.
- `docs/Access-Matrix.md` перегенеровано: endpoints **224** без змін; `common` sources 181→**185** (додано 4 класи гейта).

### Відхилення

- Antrun **3.1.0**, не 3.3.1: 3.3.1 не існує/не резолвиться; 3.1.0 є в локальному Maven-репозиторії.
- `mvn compile` сам по собі не доходить до `process-classes`, тому metadata генерується на `test/package/run`; за відсутності metadata гейт OFF, що безпечно.
- Фактична збірка з checkout `main` не виконувалася (перемикання заборонено); OFF доведено synthetic refs і збіркою без git.
- Equipment-маршрутів, картки, вкладки й стилів ще немає: #521 дає механізм, #525/#527/#528 підключатимуть їх через нього.
- Майбутні API-тести equipment мають надсилати `X-Equipment-Build-Sha`; інакше 409 є очікуваним.

**Commit EQ-02:** `e66a6bd8` — `feat: gate equipment checks by exact branch provenance` (`Refs #521`). Код модуля обладнання ще не доданий; це інфраструктурний гейт.

## 12. EQ-03 (#522) — 10 міграцій core

**Статус:** PASS на ізольованому PostgreSQL. Fresh ON, upgrade з базової схеми 022 + seed, повторний старт і OFF-режим перевірені. Rollback не виконувався: відновлення — нова чиста БД/шаблон, без руйнівного відкату робочої схеми.

### Файли

- Додано 10 SQL: `backend/common/src/main/resources/db/changelog/core/023-equipment-checks.sql` … `032-equipment-user-access.sql` (байтово з архіву, UTF-8).
- `db.changelog-master-core-equipment.yaml` (ON root) тепер include базового master + `core/023…032`.
- Базовий `db.changelog-master-core.yaml` **не змінювався**, тому OFF-ланцюг до 022 ідентичний.
- Реальний довідник у `023` використано як надано: **9 приміщень / 89 позицій**. Назви в цьому документі не дублюються.

### Ізольоване середовище

- Тимчасовий кластер PostgreSQL **18.4** на `127.0.0.1:55432` (локальний орієнтир репозиторію — 16; SQL перевірено на 18, сумісність із 16 залишається цільовою для CI).
- Окремі scratch-БД: `eq522_core_fresh`, `eq522_core_upgrade`, `eq522_icu`, `eq522_med`, `eq522_prosth`; спільні/робочі БД не використовувалися.
- App JAR запускався на `:18085` з `APP_SEED_DATA_ENABLED=true`, `APP_LDAP_ENABLED=false`; SMTP/MIS не використовувалися.

### Результати

| Перевірка | Результат |
|---|---|
| Fresh ON | **37** changesets; **9** equipment-таблиць; **9** приміщень; **89** позицій; **40** прав (4 `EQUIPMENT_*`); 9 users; schedule `09:00/1/2`; `users.equipment_access=NONE/0` |
| Upgrade з бази 022 + seed (27 changesets, 9 users, 36 прав) | **37** changesets; 10 equipment-changesets; 9/89; 4 нові права; 9 users збережені; `equipment_check` порожня |
| Повторний старт ON | 37 changesets, 9 приміщень, 89 позицій — без повторних змін |
| OFF (JAR з metadata OFF, ті самі SQL у JAR) | **27** changesets, **0** equipment-таблиць, 36 прав; нові колонки не читаються |
| Обмеження | `kind` CHECK, room FK, `equipment_access` CHECK, weekday CHECK — відхиляють невалідні значення |
| Унікальність | `equipment_check_correction` PK `(check_id,revision)` + UNIQUE `(check_id,request_id)`; `equipment_inventory_change.reversal_of` UNIQUE; `equipment_retirement` UNIQUE `replacement_id/request_id` |
| Гранти | `role_permissions` для `EQUIPMENT_*` = **0** (права додаються без автоматичної видачі) |

### Команди

- OFF JAR: `mvn -pl app -am clean package -DskipTests` з `PATH` без Git → metadata `enabled=false`; запуск на scratch-БД → 27 changesets, 0 equipment.
- ON JAR: та сама команда з нормальним `PATH` → metadata `enabled=true`; fresh/upgrade/restart.
- Перевірки: `psql` до `databasechangelog`, `information_schema.tables`, `equipment_room`, `equipment_item`, `permissions`, `pg_constraint`, `role_permissions`; `nextval('equipment_item_id_seq')` після seed — коректний.
- Кластер і scratch-БД після перевірки зупинені/видалені; робочі БД не чіпалися.

### Відхилення

- Фактичний PostgreSQL 18.4, не 16; SQL не використовує 17/18-специфічних конструкцій. CI/приймальна перевірка на PG 16 — окремий пункт.
- Rollback-блоків у 10 міграціях немає (D2). Відновлення зафіксовано як нова БД/шаблон; руйнівний відкат не виконувався.
- `023` містить реальний довідник за рішенням власника 2026-12-12; у GitHub-задачу назви не публікувалися.
- Java/TSX модуля ще не додано; API-перевірки (21 операція) — наступні задачі.

**Commit EQ-03:** `06067aea` — `feat: add equipment core migrations behind the branch gate` (`Refs #522`).

## 13. EQ-04 (#523) — права, рівні працівників і URL-обмеження

**Статус:** PASS. Персональний рівень доповнює рольову матрицю, не змінює її; OFF приховує й відхиляє equipment-коди навіть за наявності старих рядків.

### Зміни

- `PermissionCodes` — чотири канонічні `EQUIPMENT_*` і `isEquipment/equipmentCodes`.
- `PermissionCatalog` — 4 `Def` у категорії «Обладнання» (36→**40** кодів, 5→**6** категорій); у `defaultMatrix` жодного гранта не додано; порядок наявних категорій збережено (Обладнання — остання).
- `PermissionRepository` — `Optional<String> equipmentAccess(long id)` з `is_deleted IS NOT TRUE`; OFF не читає колонку.
- `PermissionService` — `has`/`hasAny` враховують рольові гранти + персональний рівень; `permissionsForUser(role,id)` додає персональні права в нову множину; `hasForRole`/`permissionsFor`/`matrix` зберігають рольову семантику; OFF фільтрує equipment-коди; `setRolePermission` відхиляє grant equipment-коду за OFF; `seedIfEmpty` сіє лише активний каталог.
- `UserController` — `/me/permissions` передає роль та фактичний ID; `AdminController` валідовує код за активним каталогом.
- `PermissionServiceTest` 25/25, `UserControllerTest` 2/2, `AdminPermissionsIntegrationTest` **10/10** на scratch PostgreSQL (включно з двома DOCTOR-користувачами).

### Матриця фактичної поведінки

| Стан | Рольові гранти | Персональні | `/me/permissions` |
|---|---|---|---|
| `NONE` | збережені | — | лише рольові |
| `WORKER` | збережені | `EQUIPMENT_CHECK` | рольові + CHECK |
| `MANAGER` | збережені | CHECK/HISTORY/MANAGE/CORRECT | рольові + всі 4 |
| `ADMINISTRATOR` | збережені | не потрібні | рольові + всі 4 (runtime, без grant-рядків) |
| `GUEST`, soft-deleted, без автентифікації | — | — | без equipment |
| `AUDITOR` | збережені | не застосовуються | без equipment (поза `EQUIPMENT_ROLES`/URL-ceiling) |
| OFF | equipment-гранти ігноруються | не читаються | без equipment; каталог 36 |

- **Два працівники однієї ролі:** у `AdminPermissionsIntegrationTest` doctor1=MANAGER, doctor2=WORKER; перший бачить 4 коди, другий — лише CHECK. Після `MANAGER→NONE` перший бачить лише рольову матрицю, другий не змінюється. Персональні права не кешуються на ролі.
- **URL-ceiling:** фінальний `/api/**` = `CLINICAL_ROLES` (DOCTOR, NURSE, HEAD_OF_DEPARTMENT, ADMINISTRATOR, ADJACENT_SPECIALIST, PROSTHETIST, PROSTHETICS_ADMINISTRATOR); AUDITOR/GUEST не входять. `ADMINISTRATOR` уже входить, тому окреме equipment-правило не потрібне; `MODULE_ADMIN_ACCESS` не дає персональних призначень.
- **OFF без нових колонок:** `EquipmentProvenance` OFF → `hasForRole`/`permissionsFor` не повертають equipment; `permissionsForUser`/`hasAny` не викликають `equipmentAccess`; каталог 36. У `PermissionServiceTest` це перевірено `verify(... never())`.

### Команди

- `mvn -pl common test` — **293/0** (17 LDAP-gated skips).
- `mvn -pl icu-chart -am test-compile -DskipTests` — BUILD SUCCESS.
- `mvn -pl icu-chart -am test -Pintegration-test -Dtest=AdminPermissionsIntegrationTest` на scratch PostgreSQL — **10/10** (0 skips; gate ON).
- `docs/Access-Matrix.md` — 224 endpoints без змін; source count не змінився (лише редаговані файли).

### Відхилення

- `EQUIPMENT_ROLES` дублює `CLINICAL_ROLES` у `PermissionService` (модуль common не може імпортувати package-private `ClinicalSecurityRules`); склад звірено тестом.
- `PERMISSION` definitions on a fresh DB: SQL 003/005/…/028 already seed 40 rows; Java `seedIfEmpty` is a fallback and now filters by gate.
- Admin `/me/permissions` includes all four equipment codes at runtime (explicit decision, no `defaultMatrix` grant); `hasForRole` remains strict matrix semantics as required.
- Повний URL-E2E для equipment-контролерів буде після #525–#527; зараз перевірено unit/integration рівень.

**Commit EQ-04:** `b6f39fd8` — `feat: add equipment permissions and personal access levels` (`Refs #523`).

## 14. EQ-05 (#524) — Audit v2, core-транзакції та контракти помилок

**Статус:** інфраструктуру і всі 11 `platform.equipment.*` дій виконано; кожна дія, маршрут і coverage-запис додані разом зі своєю операцією (#525–#537), як вимагає issue. Фіктивних catalog-записів немає.

### Механізм

- `EquipmentCommandExecutor` — виконує команду і канонічну подію в **одній** `coreTransactionManager` транзакції через `TransactionTemplate`; пише напряму `platformAuditEventWriter`, а не fail-safe `AuditEventRecorder`. Помилка аудиту відкочує команду; `null` event = повтор/без змін.
- `CoreDatabaseConfig.coreJdbcTemplate` — `JdbcTemplate` на `coreLazyDataSource`; JDBC-команда бачить ту саму core-транзакцію, що й JPA. Окремі `DataSourceTransactionManager` у контролерах заборонені.
- `EquipmentAuditActions` — канонічні назви 11 дій (8 записувальних + 3 читання); `EquipmentErrorCodes.RECIPIENTS_INVALID` — машинний код для UI.
- `GlobalExceptionHandler` — `ResponseStatusException` 400/401/403/404/409/422 → `ErrorResponse(code,message,correlationId)`; 5xx detail-free. Очікувані клієнтські помилки більше не стають 500.
- Автор — з довіреного `Authentication`/`AuthUsers` (не системний `0L`); у подіях лише дозволені поля/коди, без ПІБ/логінів/адрес/текстів.

### Відповідальність 8 команд

| Команда | Пропонована дія | Власник |
|---|---|---|
| `PUT /access/{id}` | `platform.equipment.access.change` | #525 |
| `POST /` | `platform.equipment.check.create` | #526 |
| `POST /{checkId}/corrections` | `platform.equipment.check.correct` | #530 |
| `POST /inventory` | `platform.equipment.inventory.change` | #531 |
| `POST /inventory/retirements` | `platform.equipment.inventory.retire` | #532 |
| `PUT /schedule` | `platform.equipment.schedule.change` | #533 |
| `PUT /schedule/recipients` | `platform.equipment.recipients.change` | #535 |
| `POST /schedule/notifications/test` | `platform.equipment.notification.test` | #537 |

Значущі читання (журнал/звіт/попередній перегляд) отримали окремі події за правилами проєкту в #528/#534/#536; #537 додав `platform.equipment.notification.test` (DELIVERY, MANDATORY) з днем і результатом, без адреси чи тексту листа. Друк з браузера не вважається доказом фізичного друку.

### Перевірки

- `EquipmentCommandExecutorTest` — **3/3**: commit, rollback при збої writer, replay (`null` event) без дублю.
- `GlobalExceptionHandlerTest` — **11/11**, включно з 400/404/409/500 mapping.
- `EquipmentCommandIntegrationTest` (scratch PostgreSQL) — **2/2**: `coreJdbcTemplate` бачить ту саму транзакцію й відкочується; executor комітить успішну команду та відкочує збій.
- `mvn -pl common test` — **297/0** (17 LDAP-gated skips); `docs/Access-Matrix.md` перегенеровано: 224 endpoints, common sources 185→**188**.
- `EquipmentCommandIntegrationTest` використовує лише `system_settings`; після тесту рядки прибрані.

### Відхилення

- Реальні audit actions і маршрути ще не додані: за правилом issue вони з'являються разом з операцією; coverage gate залишається на базовому наборі.
- Повний integration-тест «команда + фактична equipment-подія + rollback» буде доданий з першою операцією (#525); зараз атомарність доведена unit-тестом writer і JDBC-транзакційним тестом.
- Контролерів ще немає, тому правило «контролер не залежить від репозиторію/бізнес-логіки» зафіксовано для наступних задач, а не перевірено на equipment-коді.
- `ModuleBoundaryTest`/`AuditCoverageGateIntegrationTest` не змінювалися; нові класи не є mapping-контролерами.

**Commit EQ-05:** `aca43ad8` — `feat: add transactional equipment command and audit boundary` (`Refs #524`).

## 15. EQ-06 (#525) — адміністративне керування персональним доступом

**Статус:** PASS. API, аудит, конкурентність і UI-вкладка реалізовані; ручний AD-сценарій двох облікових записів залишається для EQ-19.

### Реалізація

- `EquipmentAccessController` — thin adapter, `@Conditional(EquipmentEnabledCondition.class)`, `GET`/`PUT` з `@PreAuthorize("hasRole('ADMINISTRATOR')")`.
- `EquipmentAccessService` — `GET` повертає лише `{id,name,login,level,revision}` для активних ролей з `EQUIPMENT_ROLES`; `PUT` перевіряє ревізію/роль/видалення, умовно оновлює `users`, пише `equipment_access_change` і Audit v2 в одній core-транзакції.
- Повтор без фактичної зміни — 204 без історії/події; застаріла ревізія або зниклий/непридатний користувач — 409; невалідний рівень/ревізія — 400.
- Audit action `platform.equipment.access.change` доданий **умовно** (161 ON / 160 OFF, platform 21/20) разом з `audit-action-coverage-equipment.json`, `audit-route-coverage-equipment.json` і `EquipmentAccessIntegrationTest`; base-реєстри для OFF не змінені.
- UI: `AdminPage` має `TabsTrigger`/`TabsContent` за `EQUIPMENT_ENABLED && isDiAdmin`; компонент lazy-завантажується лише ON, вкладка не запускає запит, поки не відкрита. `EquipmentAccess.tsx` — пошук нечутливий до регістру/українських літер, очищення вибору, loading/empty/error+retry, три рівні, блокування незмінного/порожнього/під час запиту, 204 → підтвердження + перезавантаження ревізії, 409 → очищення вибору + reload без автоповтору.

### Докази

| Перевірка | Результат |
|---|---|
| `EquipmentAccessIntegrationTest` (scratch PostgreSQL) | **2/2**: `NONE→WORKER→MANAGER→NONE`; два DOCTOR одночасно з різними рівнями; загальний `EQUIPMENT_HISTORY` збережений після зняття персонального; конкурентні PUT з ревізією 1 → один 204 + один 409, history 3, audit +3; HOD/NURSE 403 |
| `AuditCoverageGateIntegrationTest` | **3/3**; catalog 161 ON, route/action registries merged only ON |
| `ModuleBoundaryTest` | **10/10** (mutating PUT має `@PreAuthorize`) |
| Backend common | **297/0** (17 LDAP-gated skips) |
| Frontend | `AdminPage` + `EquipmentAccess` **17/17**; full build/lint/tsc green |
| AccessMatrix | **226** endpoints (common 190; +2 для #525) |
| ON/OFF bundle | ON містить `EquipmentAccess` chunk 4.8 KB; OFF-збірка без Git не містить жодного `EquipmentAccess` chunk |

### Відхилення

- `EquipmentAccess.tsx` використовує нативний `<select>` (доступний, стабільний у Vitest) замість Base UI Select; стилі/поведінка відповідають проєкту.
- Повторний вхід і два AD-облікові записи — ручний крок EQ-19; автоматично перевірено `/api/users/me/permissions` після зміни рівня.
- `GET` не повертає `auditor1`/GUEST; `MODULE_ADMIN_ACCESS` не дає доступу до access API (лише `ADMINISTRATOR`).
- Action/route coverage для equipment зберігається в окремих ON-файлах, щоб OFF-реєстри залишалися точними.

**Commit EQ-06:** `4c1f98cd` — `feat: add admin personal equipment access management` (`Refs #525`).

## 16. EQ-07 (#526) — каталог і незмінний знімок перевірки

**Статус:** PASS (API). Форма/екран — у #527; журнал — у #528.

### Реалізація

- `EquipmentCheckController` (thin, `@Conditional`) — `GET /api/equipment-checks/catalog` і `POST /api/equipment-checks`; `@PreAuthorize` на кожному методі: `ADMINISTRATOR` або `EQUIPMENT_CHECK`/`EQUIPMENT_HISTORY`.
- `EquipmentCheckService` — каталог лише активних позицій, впорядкований кімната/ID; порожні кімнати не пропонуються.
- `POST` приймає `{id: UUID, room, kind: weekly|extra, answers: {id:bool}, notes?: {id:string}}`, повертає **204 без тіла**. Сервер визначає `user_id/full_name`, `room_name`, `created_at` і назви позицій.
- `weekly` — точна рівність активних ID кімнати; `extra` — непорожня підмножина. Відповіді: 1…500, лише активні ID, без null. Опис: лише для `false`-відповіді, непорожній після trim, ≤1000; відсутній словник → порожній.
- `equipment_check.items` — відсортований JSONB `[{id,name,ok,note}]`; `FOR SHARE` на кімнаті/позиціях утримує склад під час транзакції. Повтор UUID спершу порівнюється з **оригінальним** знімком (не з поточним довідником); однаковий повтор → 204 без нового рядка/події, розбіжність або інший виконавець → 400 без розкриття вмісту.
- `platform.equipment.check.create` додано умовно (162 ON / 160 OFF, platform 22/20) разом з route/action registries і тестом; подія пише в тій самій core-транзакції, лише якщо рядок реально вставлено.

### Докази

`EquipmentCheckIntegrationTest` (scratch PostgreSQL) — **5/5**:
- weekly snapshot 7 позицій; audit 1; identical replay → 1 рядок/1 подія; зміна відповіді/інший виконавець → 400;
- rename/move позиції після перевірки → repeat 204, історичний name не змінився;
- extra subset + note trim; невалідні weekly/extra, чужі/неактивні ID, 0/501 відповідей, 1000/1001 символів, kind/room, note на true, blank note, missing UUID → 400;
- 500 позицій у синтетичній кімнаті → 204 і snapshot 500; 501 → 400;
- дві одночасні однакові спроби → обидві 204, один рядок, одна подія;
- `MANAGE` і `CORRECT` окремо → 403; `CHECK` → 204; порожня кімната не в каталозі.

`AuditCoverageGateIntegrationTest` **3/3**, `ModuleBoundaryTest` **10/10**, backend common **297/0** (17 LDAP-gated skips), AccessMatrix **228** endpoints (common 192).

### Відхилення

- Frontend-форма/мобільний екран ще не підключені (#527); API-контракт готовий.
- Повторна планова перевірка з **новим** UUID дозволена; повтор того самого UUID — лише ідентичний.
- `items` для `extra` містить лише надіслані позиції; для `weekly` — усі активні.
- Перевірка 500 позицій використовує синтетичну кімнату й прибирається після тесту; audit-події append-only, тому перевіряються за унікальним target ID.
- `CORRECT` без `HISTORY` не дає ні каталогу, ні створення; `HISTORY` дозволяє створення (за рішенням архіву/матриці).

**Commit EQ-07:** `3c676bcc` — `feat: store equipment check snapshots with catalog validation` (`Refs #526`).

## 17. EQ-08 (#527) — картка модуля, маршрут і мобільна форма

**Статус:** PASS для форми/маршруту/картки; повний browser-прохід 360/768/1280 — у #538.

### Вхід і права

- `src/equipment/access.ts` — єдине обчислення `visible/canCheck/canHistory/canManage/canCorrect`: HISTORY дозволяє чек-лист, CORRECT без HISTORY нічого не дає, MANAGE без CHECK/HISTORY не вантажить каталог.
- `AppSelectorPage` показує картку «Перевірка обладнання» / «Центр реабілітації» з Wrench; `hasNoModules` враховує її.
- `App.tsx` — окремий ON-only lazy route `/equipment-checks` з `Guard` (ADMINISTRATOR або CHECK/HISTORY/MANAGE); OFF-збірка не містить equipment chunks і редіректить на `/select`.
- Сторінка має власний header `/superhumans.svg`, посилання «← До вибору додатка»; вкладки наступних задач не додаються, доки немає готової функції.

### Форма

- Каталог тягнеться лише коли `canCheck`; loading/error+retry/empty стани.
- Кабінет + «Планова»/«Позапланова»; групування за стабільним ID; «Перевірено X із Y»; кожна позиція має підписану радіогрупу без попереднього вибору.
- «Додати опис несправності» лише для false; textarea ≤1000; вибір true очищає опис; порожні примітки не надсилаються.
- Зміна кімнати/виду очищає відповіді/примітки й генерує новий UUID; відповіді не переносяться між позиціями.
- `busy` + `savingRef` блокують подвійне натискання; після 204 — статус і очищення; після невдачі — збережені введення, той самий UUID і кнопки «Повторити збереження»/«Оновити перелік»; 400 показує застарілий довідник без хибного успіху.
- CSS `.equipment` scoped, mobile breakpoint 700px, touch-зони ≥44px, `overflow-wrap:anywhere`, focus-visible.

### Докази

- `EquipmentChecks.test.tsx` — **5/5**: weekly payload/note/UUID, retry same UUID + double-submit, catalog error retry, MANAGE-only без запиту, empty catalog.
- `AppSelectorPage.test.tsx` — картка для CHECK/HISTORY/MANAGE, відсутня для CORRECT-only; `AdminPage`/`EquipmentAccess` 17/17; повний frontend **148 файлів / 1284 тести green**, lint 0 errors (21 baseline warning), `tsc` clean, `npm run build` green.
- ON build: `EquipmentChecks` chunk ~7.1 KB, `EquipmentAccess` ~4.6 KB; OFF build (PATH без Git): жодного `Equipment*` chunk.
- Backend API #526/#525 перевірені на scratch PostgreSQL; форма використовує той самий relative `/equipment-checks` client path.

### Відхилення

- Вкладка журналу додана в #528; вкладки звіту/обладнання/графіка з'являться в #531/#533/#534. Для MANAGE-only поки показується чесне пояснення, а не порожній екран.
- Browser-перевірка 360/768/1280, клавіатури й touch-зон — у #538 (unit/CSS контракт зараз).
- Direct URL без прав/за OFF перевіряється Guard/бандл-контрактом; E2E — #538.
- `crypto.randomUUID` у тестах стабиться; у браузері — нативний.

**Commit EQ-08:** `fc6a262a` — `feat: add equipment module card, route and mobile check form` (`Refs #527`).

## 18. EQ-09 (#528) — журнал за київською добою

**Статус:** PASS (API + UI). Друк — #529, виправлення — #530, browser-прохід — #538.

### Вибірка

- `GET /api/equipment-checks?from=YYYY-MM-DD&to=YYYY-MM-DD`, `EQUIPMENT_HISTORY` або `ADMINISTRATOR`; `CHECK` без `HISTORY` → 403. Обидві дати обов'язкові, зворотний інтервал → 400 (перевірка і в контролері, і в сервісі).
- Межі рахуються календарно в `Europe/Kyiv`: `created_at >= (from::date::timestamp AT TIME ZONE 'Europe/Kyiv')` і `created_at < ((to + 1)::date::timestamp AT TIME ZONE 'Europe/Kyiv')`. Це коректно для 23-годинної весняної і 25-годинної осінньої доби.
- Порядок `created_at DESC, id ASC`; однакові позначки часу впорядковуються за UUID. Час віддається як `DD.MM.YYYY HH:mm` у Києві.
- `items = COALESCE(corrected_items, items)::text`: журнал показує виправлений знімок, якщо він є, і не підставляє поточний довідник. `location`/`inspector` беруться зі знімка перевірки.
- `platform.equipment.check.history.view` (VIEW, RECOMMENDED+READ) емітиться на межі контролера один раз на відкриття; `affectedRecords` = кількість рядків. Каталог: **163 ON / 160 OFF** (platform 23/20). GET не є мутаційним маршрутом, тому route-registry не розширювався.

### Інтерфейс

- `EquipmentJournal` — окремий компонент; вкладка «Журнал перевірок» з'являється лише з `HISTORY` (CHECK-only її не бачить). Перемикання вкладки розмонтовує журнал і скидає вибір.
- Початковий період — сьогодні за Києвом (`sv-SE` дата з `timeZone: 'Europe/Kyiv'`). Окремі стани: некоректний період, завантаження, помилка з «Спробувати ще раз», порожній період, некоректна відповідь. Порожнеча не плутається з помилкою.
- Групування за `location`, сортування `localeCompare('uk', {numeric:true})`; на старті всі групи згорнуті, відкритий один кабінет. Перший лист — найновіший; для кількох перевірок нативний select показує час, вид і працівника, значення — UUID.
- Лист: `Форма ЗП-СОП-14-14/05`, назва, кабінет/відділення, час/вид, таблиця №/назва/так/ні з описом несправності, виконавець і місце підпису. `data-check-id` і `data-revision` готують вибір для #529/#530; ревізія також видима як «Редакція N».
- Відповіді застарілих запитів ігноруються через cleanup-прапорець ефекту. «Оновити» перечитує той самий період і **не** скидає вибраний UUID; зміна періоду скидає і кабінет, і лист.
- Єдина типізована межа `frontend/src/equipment/checkSheet.ts`: `items` (JSON-рядок або масив) → `{id,name,ok,note}`, перевірка UUID/часу/ревізії/виду, заборона дублів ID, сортування позицій за ID; некоректна відповідь відхиляється повністю, а не частково. Цей самий парсер використають друк і виправлення.

### Докази

- Backend: `EquipmentCheckIntegrationTest` **7/7** (додано Kyiv-межі/перехід часу/однакові позначки/порожній період/виправлений знімок/audit; збереження кабінету після переміщення; матриця CHECK/HISTORY/MANAGE/CORRECT). `AuditCoverageGateIntegrationTest` **3/3**, common **297/0** (17 LDAP-gated skips), `ModuleBoundaryTest` **10/10**.
- `docs/Access-Matrix.md` перегенеровано: **229** endpoints (ownership 41), common 192 джерела; рядок `GET /api/equipment-checks` має `hasRole('ADMINISTRATOR') or @permissionService.has('EQUIPMENT_HISTORY')`.
- Frontend: `EquipmentJournal.test` **4/4**, `checkSheet.test` **18/18**, `EquipmentChecks.test` **6/6**, `AppSelectorPage.test` **5/5**; повний Vitest **150 файлів / 1307 тестів green**, lint 0 errors (21 baseline warning), `tsc` clean, `npm run build` green.
- OFF-збірка (PATH без Git) не містить жодного `Equipment*` chunk; ON-збірка містить lazy `EquipmentChecks` + CSS, журнал входить до того самого чанка.

### Відхилення

- Кнопка виправлення не додана: це #530 (вибір і ревізія вже доступні через `data-check-id`/`data-revision`).
- Додано кнопку «Оновити» для повторного читання того самого періоду — вона потрібна для збереження вибору після майбутньої корекції; у архіві її не було.
- `items` на дроті лишається JSON-рядком (як в архіві); конверсія — лише в `checkSheet.ts`.
- E2E 360/768/1280 і клавіатура — #538; ручні перевірки не виконувалися.

**Commit EQ-09:** `32910a43` — `feat: add the equipment journal with Kyiv-day history` (`Refs #528`).

## 19. EQ-10 (#529) — друк форми ЗП-СОП-14-14/05

**Статус:** PASS (unit + локальний A4 PDF). Browser-прохід 360/768/1280 — #538; виправлення — #530.

### Джерела й компоненти

- Заголовок і контакти — **обидва надані PNG без перемальовування**: `print-heading.png` (279x56) і `print-contacts.png` (334x83), скопійовані з архіву `module/frontend/src/assets/equipment/` у `frontend/src/assets/equipment/`. У репозиторій додано лише ці два файли; PDF і тимчасовий harness не комітяться.
- `EquipmentPrintSheet.tsx` — паперовий лист: шапка, назва, форма, дата/час, таблиця з обома галочками, ПІП виконавця, порожня лінія для ручного підпису, контакти. Описи несправностей у друк **не** потрапляють (лишаються в журналі).
- `printSheet.ts` — правила резервних рядків: `612` 4 нумеровані, `712` 6 нумеровані, `717` 6 без нумерації, `617` 7 без нумерації; лише `weekly` і лише ці кімнати; `max(0, minimum - actual)`. `extra` та інші кімнати — 0. `20+` позицій → `paper-long` (компактний шрифт).
- `equipment-print.css` — іменована сторінка `@page equipment-check {size:A4 portrait;margin:0}`, прихований на екрані `.equipment-print-set`, ізоляція через `:has(.equipment-print-set)`; екранний журнал/шапка/кнопки не друкуються. Кожен наступний лист — `break-before:page`; рядки й підпис — `break-inside:avoid`.

### Потік друку

- «Друкувати цей лист» фіксує **рівно один UUID**, навіть якщо вибрано старіший лист; для `revision > 0` підпис «Друкувати виправлений лист» і друкуються актуальні (виправлені) відповіді.
- «Друкувати за період» бере **всі** листи поточного періоду незалежно від відкритої групи.
- Перед `window.print()`: `flushSync` синхронізує DOM, потім очікуються `document.fonts.ready` і `decode()` обох PNG. Помилка ресурсу → повідомлення, `window.print()` не викликається, print set прибирається.
- `afterprint` очищає print set; listener знімається при демонтуванні. Під час завантаження/некоректного періоду/порожнього набору кнопки заблоковані, старий print set скидається при зміні періоду.

### PDF-перевірка (локально, ізольований Chromium)

- Harness: тимчасова Vite-сторінка з реальним `EquipmentPrintSheet` у реальній структурі `.equipment > .equipment-journal > .equipment-print-set`, синтетичні дані, viewport 1280x900.
- Друк: Playwright Chromium headless, `page.emulateMedia({ media: 'print' })`, `page.pdf({ printBackground: true, preferCSSPageSize: true })`.
- Результат: **8 листів → 9 фізичних сторінок**, усі **A4 594.96x841.92 pt**:
  1. `612` weekly, 2 позиції + 2 нумеровані резервні → 1 стор.
  2. `712` weekly, 0 позицій + 6 нумерованих → 1 стор.
  3. `813` weekly, 19 позицій → 1 стор.
  4. `813` extra, 22 позиції (compact) → 1 стор.
  5. `813` extra, 60 позицій, revision 3 → 2 стор. (1–36, потім 37–60 + підпис).
  6. `717` weekly, 0 позицій + 6 без нумерації → 1 стор.
  7. `617` weekly, 0 позицій + 7 без нумерації → 1 стор.
  8. `812` extra, 20 позицій (compact) → 1 стор.
- Перевірено: жодної сторінки лише з шапкою/підписом; жодного порожнього останнього аркуша; екранні «Screen … must not print» не з'явилися в PDF (screen_leak=false на всіх 9 сторінках); повторна шапка таблиці на сторінці 6; підпис лише на останній сторінці 60-позиційного листа.
- **Знайдений і виправлений дефект архіву:** у 717/617 резервні рядки мали звичайний пробіл у першій клітинці й у Chromium print стискалися до нульової висоти (таблиця виглядала як одна чорна смуга). Замінено на non-breaking space (`\u00A0`); після цього 6/7 рядків видно. Це відхилення від архіву, зафіксоване тестом.
- PDF збережено поза git у тимчасовому каталозі сесії (`eq-print-check-4.pdf`); у репозиторій бінарники не додаються.

### Докази

- `EquipmentPrintSheet.test` **10/10**: чотири варіанти резервних рядків, extra/інша кімната, нумерація після фактичних позицій, обидві галочки, ПІП/порожній підпис, 19/20/22/60, CSS-контракт (A4, ізоляція, `break-before`, відсутність глобального `@page`).
- `EquipmentJournal.test` **7/7**: журнал + `[1,3]` (вибраний → період), зворотний вибір старішого, `afterprint`, виправлений лист/ревізія, помилка ресурсу.
- Повний frontend **151 файл / 1320 тестів green**, lint 0 errors (21 baseline warning), `tsc` clean; ON build містить lazy equipment chunk, OFF build — жодного `Equipment*` chunk.
- Backend/API у #529 не змінювалися; #528-контракт журналу використано без змін.

### Відхилення

- Візуальна A4-перевірка виконана локальним ізольованим Chromium, не через повний застосунок/логін; це той самий компонент і CSS, але не E2E-прохід #538.
- PDF не комітиться (бінарний артефакт); у документі зафіксовано кількість сторінок і параметри.
- Реальні принтери/поля принтера не перевірялися; `@page` margin 0 і фізичний друк — ручна перевірка #539.
- Корекція тут перевірялася лише на даних; сам flow виправлення — EQ-11 (#530).

**Commit EQ-10:** `eff45dfd` — `feat: print the equipment checklist form on A4` (`Refs #529`); `09377c1c` — `fix: track the equipment print assets` (`Refs #529`; `.gitignore` exception після загального `*.png`).

## 20. EQ-11 (#530) — виправлення з ревізіями

**Статус:** PASS (API + UI + транзакційний відкат).

### Контракт

- `GET /api/equipment-checks/{checkId}/corrections` — `HISTORY` або `ADMINISTRATOR`; історія за спаданням `revision`; поля `revision, name, item, wasOk, wasNote, ok, note, reason, actor, time`; час `DD.MM.YYYY HH:mm` за Києвом. Відсутній лист → 404 (архів повертав порожній список).
- `POST /api/equipment-checks/{checkId}/corrections` — `ADMINISTRATOR` або одночасно `CORRECT` і `HISTORY`; тіло `{requestId, revision, item, ok, note, reason}`; успіх/ідемпотентний повтор → 204. `requestId` — UUID, `revision` ≥ 0, `item` ≥ 0 обов'язкові; причина після trim 1–1000; опис після trim ≤1000; для `ok=true` опис мусить бути порожнім.
- Первинний `items`, місце, час, автор і вид перевірки не змінюються. `corrected_items` — overlay, одна позиція за ревізію, порядок збережено, `revision` + 1.

### Транзакція й ідемпотентність

- `EquipmentCorrectionService` + `EquipmentCommandExecutor`: один core-транзакційний блок `FOR UPDATE` → перевірки → `INSERT equipment_check_correction` → `UPDATE equipment_check` → `platform.equipment.check.correct`. Помилка будь-якого кроку відкочує все; audit пишеться лише для реально створеної ревізії.
- Повтор `(checkId, requestId)` перевіряється **до** поточної ревізії: точний збіг актора, базової ревізії, позиції, `ok`, нормалізованих `note`/`reason` → 204 без рядка/події. Той самий UUID з іншим вмістом → 409. Повтор після пізнішої незалежної корекції також 204.
- Конкурентні різні запити до однієї ревізії: один 204, один 409, один рядок і один audit. Стара ревізія → 409; незмінені значення або стороння/відсутня позиція → 400; відсутній лист → 404.
- Audit v2: `platform.equipment.check.correct` (UPDATE, BUSINESS, MANDATORY+WRITE) → **164 ON / 160 OFF** (platform 24/20); route registry `POST /api/equipment-checks/{checkId}/corrections`; action registry вказує на `EquipmentCorrectionIntegrationTest`.

### Інтерфейс

- `EquipmentCorrection` вбудований у вибраний лист. За `revision > 0` усі читачі бачать «Виправлено · Історія (N)»; історія показує «Було/Стало», опис, причину, час і виконавця. Редактор — лише з `CORRECT` (і `HISTORY`, бо це журнал).
- Редактор: позиція (назва і номер), поточне значення/опис, `Справність`, опис лише для «ні», обов'язкова причина; незмінена форма та повторний клік заблоковані; 409 закриває стару редакцію, показує «Оновити журнал» і перечитує той самий UUID.
- Після успіху журнал перечитує поточний період, зберігає вибір UUID, оновлює ревізію та print set; кнопка стає «Друкувати виправлений лист», а галочка в друкованому листі береться з `corrected_items`.
- Історія проходить ту саму типізовану межу `checkSheet.ts` (`parseCorrectionHistory`), некоректна відповідь показується локально.

### Докази

- Backend `EquipmentCorrectionIntegrationTest` **3/3**: дві послідовні корекції (0→1→2, `previous_item` до кожної, оригінал незмінний), точний повтор, 409-конкурентність, 400/404/403, audit 2/2, тригер `BEFORE UPDATE` → 500 і **нуль** рядків історії/ревізії/audit.
- `AuditCoverageGateIntegrationTest` **3/3**, common **297/0** (17 LDAP-gated skips), `ModuleBoundaryTest` **10/10**, checkstyle 0.
- `docs/Access-Matrix.md` — **231** endpoint (ownership 41), обидва corrections-маршрути видно.
- Frontend `EquipmentCorrection.test` **7/7** (payload, незмінена форма, подвійний клік, 409, закриття при новій ревізії, історія без CORRECT, некоректна історія), `checkSheet.test` +8 (26/26), `EquipmentJournal.test` **8/8** (додано друк актуальної галочки після корекції); повний Vitest **152 файли / 1336 тестів green**, lint 0 errors (21 baseline warning), `tsc` clean, `npm run build` green; OFF build — жодного `Equipment*` chunk.

### Відхилення

- POST повертає 204 для нового запису й точного повтору; тіла відповіді немає. GET відсутнього листа — 404 (не порожній список).
- `previous_item`/`corrected_item` зберігають усі поля позиції; audit навмисно не дублює текст опису/причини (вони в append-only історії).
- Повний browser/E2E 360/768/1280, клавіатура і фізичний друк — #538/#539; тут unit/API/PDF-рівень.
- Відкат перевірено тригером на `UPDATE equipment_check`; окремий мок audit-writer не додавався, бо `EquipmentCommandExecutorTest` уже доводить відкат при збої writer-а.

**Commit EQ-11:** `db39a612` — `feat: append equipment checklist corrections with revisions` (`Refs #530`).

## 21. EQ-12 (#531) — інвентаризація, переміщення та повернення

**Статус:** PASS (API + UI + транзакційний відкат). Виведення/заміна — #532; browser 360/768/1280 — #538.

### Контракт

- `GET /api/equipment-checks/inventory` — `MANAGE` або `ADMINISTRATOR`; ліве з'єднання всіх приміщень з активними позиціями; порожнє приміщення повертається з `{id:null,name:null}`.
- `GET /api/equipment-checks/inventory/movements` — лише переміщення/повернення (додавання без джерела не входить); поля `{id,item,name,source,destination,sourceId,destinationId,canReturn,actor,reason,time}`; порядок `changed_at DESC, request_id DESC`; `canReturn` істинний лише для останньої події позиції, якщо вона активна й досі в `destination`.
- `POST /api/equipment-checks/inventory` — 204; спільні `requestId`, `toRoom`, `reason` (trim 1–1000). Додавання: без `item/fromRoom/reversalOf`, нова назва 1–250, новий ID навіть при збігу назви. Переміщення: `item`, актуальний `fromRoom`, інший наявний `toRoom`, назва з БД. Повернення: `reversalOf` = останнє переміщення, той самий апарат, кабінети у зворотному порядку, нова причина й UUID.
- `equipment_inventory_change` — append-only: `request_id`, `item_id`, `name`, `from_room`, `to_room`, `actor_id`, `reason`, `reversal_of`, `changed_at`; `reversal_of` UNIQUE, тому одну подію не можна повернути двічі.

### Транзакція й узгодженість

- `EquipmentInventoryService` + `EquipmentCommandExecutor`: одна core-транзакція на команду; advisory lock за повним UUID (`hashtextextended`) серіалізує повтор/першу спробу; для move/return — `SELECT ... FOR UPDATE` позиції, перевірка `active`, актуального `from_room` і (для повернення) останньої події у тому самому порядку, що й `canReturn`.
- Точний повтор UUID: звірка актора, операції, `reason`, `reversal_of`, `from_room`, `to_room`, назви (додавання) або `item_id` (переміщення/повернення) → 204 без нового рядка/події. Той самий UUID з іншими полями → 409. Стара подія, неактивний апарат, застаріле джерело, повторне посилання → 409. Відсутня ціль/некоректний набір полів → 400.
- Аудит `platform.equipment.inventory.change` (UPDATE, BUSINESS, MANDATORY+WRITE) пише target `EquipmentItem` і перехід `roomId` у тій самій транзакції; `roomId` додано до safe-value allowlist. Каталог: **165 ON / 160 OFF** (platform 25/20). Route registry: `POST /api/equipment-checks/inventory`.
- Одночасне створення перевірки й переміщення узгоджене блокуваннями: перевірка бере `FOR SHARE` на кімнату/позиції, переміщення — `FOR UPDATE` на позицію; знімок перевірки не буває частковим, історичний чек-лист зберігає кімнату на час створення.

### Інтерфейс

- Вкладка «Обладнання кабінетів» з'являється лише з `MANAGE` (MANAGE-only відкриває її одразу; CHECK-only її не бачить). Компонент `EquipmentInventory` показує всі приміщення, номер `№` поруч із назвою, порожній стан, додавання/переміщення, історію з пошуком за назвою, номером і обома кімнатами.
- «Повернути назад» — лише за `canReturn`; форма показує напрямок `destination → source`, обов'язкову причину, підтвердження/скасування. На 409 список та історія перечитуються, форма закривається; після успіху каталог перевірки оновлюється (`onChanged`), застарілі відповіді форми прибираються.
- Подвійний клік блокується `pending` + `savingRef`; завантаження/помилка/порожній стан розділені; пошук нечутливий до регістру українських літер.

### Докази

- Backend `EquipmentInventoryIntegrationTest` **4/4**: додавання в порожню кімнату, два однаково названі апарати з різними ID, A→B→C, відмова поверненню першої події (409), C→B (204), точний replay без нового рядка/audit, конкурентні різні повернення (204 + 409), trigger-відкат (500; апарат лишився в A, 0 рядків історії, audit без змін), історичний чек-лист A проти поточної інвентаризації B, audit 4/4.
- Combined equipment suite **17/17** (inventory 4 + gate 3 + check 7 + correction 3); common **297/0** (17 LDAP-gated skips); `ModuleBoundaryTest` **10/10**; checkstyle 0; `docs/Access-Matrix.md` — **234** endpoint (ownership 41).
- Frontend `inventory.test` **17/17**, `EquipmentInventory.test` **6/6**, `EquipmentChecks.test` **6/6**; повний Vitest **154 файли / 1359 тестів green**, lint 0 errors (21 baseline warning), `tsc` clean, `npm run build` green; ON-чанк `EquipmentChecks` ~35.7 KB, OFF — жодного `Equipment*` чанка.

### Відхилення

- Виведення з експлуатації та заміна не додані: це #532; у UI немає вкладки «Історія замін», лише рухи.
- Повернення дозволене лише для останнього руху; якщо останнім був попередній return, його можна повернути назад (це теж останній рух), але те саме посилання повторно використати не можна.
- `roomId` додано до shared audit allowlist; тексти причин/описів в аудит не потрапляють.
- Advisory lock використовує повний UUID-хеш, а не лише молодші біти архіву — це зменшує зайві серіалізації, не змінюючи контракт.
- Повний browser/E2E, клавіатура й фізичний друк — #538/#539; перевірка на PG 16 — окремо від локального PG 18.4.

**Commit EQ-12:** `daba7e2f` — `feat: add room inventory, movements and controlled returns` (`Refs #531`).

## 22. EQ-13 (#532) — виведення з експлуатації та заміна

**Статус:** PASS (API + UI + транзакційний відкат).

### Контракт

- `GET /api/equipment-checks/inventory/retirements` — `MANAGE`/`ADMINISTRATOR`; `{id,item,name,source,replacementId,replacementName,actor,reason,time}`, новіші першими, час за Києвом. `name`/`source` — історичні (рядок старої позиції не видаляється).
- `POST /api/equipment-checks/inventory/retirements` — 204; `{requestId,item,room,reason,replacementName}`; `replacementName=null` — виведення без заміни; для заміни назва 1–250 після trim; причина 1–1000.
- `equipment_retirement` (`item_id` PK, `replacement_id` UNIQUE, `request_id` UNIQUE) зберігає зв'язок старого й нового ID; `equipment_inventory_change` не змінюється.

### Транзакція

- `EquipmentCommandExecutor`: advisory lock за UUID, потім `FOR UPDATE` старої позиції; перевірка `active` і точного `room`; один retirement на `item_id`. Повтор UUID після перевірки порівнює актора, позицію, кімнату, причину й нормалізовану назву заміни: точний повтор → 204 без нового апарата/рядка/події; інший payload → 409.
- `active=false` + (за потреби) рівно один новий `equipment_item` у тій самій кімнаті + `equipment_retirement` + Audit v2 — в одній транзакції. Заміна отримує новий ID, не успадковує перевірки/корекції/рухи; старий рядок і всі його перевірки лишаються.
- Помилка між деактивацією та створенням заміни (trigger) відкочує все: стара позиція активна, заміни й retirement-рядка немає.
- Audit `platform.equipment.inventory.retire` (`DISABLE`, BUSINESS, MANDATORY+WRITE), target `EquipmentItem`, перехід `status ACTIVE→RETIRED`; каталог **166 ON / 160 OFF**, route registry `POST .../retirements`.

### Інтерфейс

- У вибраному кабінеті біля кожної позиції є «Перемістити», «Замінити», «Вивести з експлуатації». Заміна/виведення мають окремі форми з поточною одиницею, причиною, підтвердженням і скасуванням; заміна не приймає порожньої назви.
- «Історія обладнання» має перемикач «Історія переміщень» / «Заміни та виведення з експлуатації». Пошук заміни/виведення працює за старою та новою назвою, обома ID і кабінетом; порожній результат і помилка розрізняються.
- Після успіху оновлюються інвентаризація, історія, `canReturn` (стара позиція більше не повертається), каталог перевірки (`onChanged`) і форма очищається; 409 перечитує список та історію.
- Історичний чек-лист і друк старої одиниці не змінюються; новий апарат у каталозі не має перевірок, тобто стан «Ще не перевірено».

### Докази

- `EquipmentRetirementIntegrationTest` **4/4**: виведення без заміни + порожня кімната знову приймає апарат; точний replay без дубля; інший payload/стара подія/неактивна позиція/wrong room → 409; заміна з тим самим ім'ям створює новий ID з окремою історією й без успадкованих перевірок; конкурентні дві заміни (204 + 409), переміщення vs виведення (204 + 409, консистентний фінальний стан); trigger-відкат заміни; історичний чек-лист зберігає стару кімнату/назву; audit 1 на факт.
- Combined equipment suite **21/21**, common **297/0** (17 LDAP-gated skips), `ModuleBoundaryTest` **10/10**, `AuditCoverageGateIntegrationTest` **3/3**, checkstyle 0; AccessMatrix **236** endpoint (ownership 41).
- Frontend: `inventory.test` **26/26**, `EquipmentInventory.test` **9/9**, `EquipmentChecks.test` **6/6**; повний Vitest **154 файли / 1371 тест green**, lint 0 errors (21 baseline warning), `tsc` clean, build green; OFF-збірка без `Equipment*` чанків.

### Відхилення

- Повторне виведення вже неактивної позиції або заміна вже виведеної — 409; відновлення/реанімація старої позиції не передбачені.
- Заміна не копіює назву автоматично: її треба явно передати (може збігатися зі старою), але ID завжди новий.
- Звіт/сповіщення (#534–#537) ще не читають retirement-події; для них збережено старі перевірки й retirement-рядок.
- Повний browser/E2E, клавіатура й фізичний друк — #538/#539; перевірка на PG 16 — окремо; ручні AD/SMTP не виконувалися.

**Commit EQ-13:** `1b18ee97` — `feat: retire equipment with an optional same-room replacement` (`Refs #532`).

## 23. EQ-14 (#533) — графік за Києвом і історія планових днів

**Статус:** PASS (API + UI + fixed-clock unit).

### API та права

- `GET /api/equipment-checks/schedule` — `CHECK`, `HISTORY`, `MANAGE` або `ADMINISTRATOR`; збережені налаштування + розраховані дати.
- `GET /api/equipment-checks/schedule/preview?checkDay&reminderDay&time` — `MANAGE`/admin; розрахунок без запису.
- `PUT /api/equipment-checks/schedule` — `MANAGE`/admin; `{checkDay?, reminderDay?, reminderTime, revision}`; дні можна опустити (зберігається поточний), ревізія обов’язкова й невід’ємна; час лише `HH:mm` (00:00/23:59 ок, 24:00/9:00 — 400).
- Відповідь `{reminderTime, revision, checkDay, reminderDay, nextCheck, reminderFor, nextReminder}`; дати ISO, `nextReminder` — ISO зі зсувом. Розрахунок не запускає жодних листів.

### Розрахунок і транзакція

- Формула: `nextCheck = nextOrSame(today, checkDay)`; нагадування — `nextOrSame(today, reminderDay)` о `reminderTime` у `Europe/Kyiv`; якщо `<= now`, +1 тиждень; `covered = previousOrSame(reminderDate, checkDay)`; поки `covered < effective`, обидві дати +1 тиждень. `effective` — максимальна дата історії зміни планового дня.
- `Clock` bean — єдине джерело часу; локальна дата зміни береться з нього (Київ), а не з SQL `now()`. `EquipmentScheduleService.preview` — чиста функція для fixed-clock тестів.
- PUT і Audit v2 `platform.equipment.schedule.change` в одній core-транзакції через `EquipmentCommandExecutor`; умовний `WHERE revision=? FOR UPDATE`; невідповідна ревізія → 409, snapshot не перезаписується. Зміна лише часу/дня нагадування не чіпає історію планових днів; зміна `checkDay` вставляє/оновлює рядок на поточну київську дату (повторна зміна того ж дня — upsert).
- Audit v2: **167 ON / 160 OFF** (7 equipment); route registry `PUT /api/equipment-checks/schedule`; AccessMatrix — **239** endpoint (ownership 41).

### Контрольні розрахунки (fixed clock)

| Вхід (Київ) | Налаштування | nextCheck | reminderFor | nextReminder |
|---|---|---|---|---|
| Пн 14.12.2026 08:00 | check 1, reminder 2, 09:00 | 14.12.2026 | 14.12.2026 | 15.12.2026 09:00 +02:00 |
| Вт 15.12.2026 08:59 | check 1, reminder 2, 09:00 | 21.12.2026 | 14.12.2026 | 15.12.2026 09:00 +02:00 |
| Вт 15.12.2026 09:00 | check 1, reminder 2, 09:00 | 21.12.2026 | 21.12.2026 | 22.12.2026 09:00 +02:00 |
| Ср 16.12.2026 08:00 | check 1, reminder 4, 09:00, effective 16.12 | 21.12.2026 | 21.12.2026 | 24.12.2026 09:00 +02:00 |
| Пн 23.03.2026 08:00 | check 1, reminder 2, 09:00 | 23.03.2026 | 23.03.2026 | 24.03.2026 09:00 +02:00 |
| Пн 30.03.2026 08:00 | check 1, reminder 2, 09:00 | 30.03.2026 | 30.03.2026 | 31.03.2026 09:00 +03:00 |
| Пн 19.10.2026 08:00 | check 1, reminder 2, 09:00 | 19.10.2026 | 19.10.2026 | 20.10.2026 09:00 +03:00 |
| Пн 26.10.2026 08:00 | check 1, reminder 2, 09:00 | 26.10.2026 | 26.10.2026 | 27.10.2026 09:00 +02:00 |

- Однакові дні (check=reminder=2) дають `reminderFor` = сам день нагадування; нагадування перед плановим днем (check 3, reminder 2) дає попередню середу за формулою `previousOrSame`.
- 00:00 і 23:59 лишаються на дні нагадування; 24:00/0/8 відхиляються.

### Інтерфейс

- `EquipmentSchedule.tsx` показує збережений графік (локалізований день, найближчу перевірку, найближче нагадування за Києвом, `reminderFor`) і явне «Автоматична розсилка: вимкнено». Редактор — лише з `MANAGE`: день перевірки, день нагадування, час; попередні дати показуються окремо від збережених.
- Пізня відповідь старого preview не перезаписує новішу чернетку (sequence + cleanup). 409 перечитує збережений графік, показує пояснення й блокує перезапис старої ревізії.
- Вкладка «Графік перевірок» доступна всім читачам; отримувачі та попередній перегляд листів не підключені (#535–#537).

### Докази

- Backend `EquipmentScheduleServiceTest` **6/6** (усі контрольні рядки вище, DST, 00:00/23:59); `EquipmentScheduleIntegrationTest` **1/1**: preview без запису, 0→1→2→3→4, time-only/reminder-only не чіпають історію, same-day upsert, конкурентні PUT 200+409, stale 409, валідація 400, минулий history-рядок збережений, audit +5, повний reset.
- Combined equipment suite **22/22**, common **303/0** (17 LDAP-gated skips), `ModuleBoundaryTest` **10/10**, `AuditCoverageGateIntegrationTest` **3/3**, checkstyle 0; AccessMatrix **239**.
- Frontend `schedule.test` **13/13**, `EquipmentSchedule.test` **5/5**, `EquipmentChecks.test` **7/7**; повний Vitest **156 файлів / 1390 тестів green**, lint 0 errors (21 baseline warning), `tsc` clean, build green; OFF-збірка без `Equipment*` чанків.

### Відхилення

- Отримувачі та preview листів — #535–#537; автоматична розсилка лишається вимкненою, SMTP-викликів немає.
- Повний browser/E2E 360/768/1280 і відмінний браузерний пояс — #538; тут Intl з явним `Europe/Kyiv` і unit-тести.
- Перевірка на PG 16 — окремо (локально PG 18.4); ручні AD/SMTP не виконувалися.
- Періодичний перерахунок/фонова задача не додається: дати обчислюються на кожен GET, чернетка — preview.

**Commit EQ-14:** `5411167a` — `feat: calculate the equipment schedule in Kyiv with revisioned history` (`Refs #533`).

## 24. EQ-15 (#534) — звіт керівника, історія стану та план

**Статус:** PASS (SQL + UI + recommended view audit).

### Контракти

- `GET /api/equipment-checks/report?from&to` — `HISTORY`/`ADMINISTRATOR`; `{items, mondays}`; невалідний/зворотний період → 400. Назва `mondays` збережена для сумісності, але містить будь-які налаштовані дні.
- `items`: `{id,name,active,room,ok,note,checked,since,faults}`; `ok=null` — перевірок немає; `room` — поточний довідник (для історії — знімок у timeline).
- `mondays`: `{day,room,done,late,checked,today}`; `late` — null для невиконаних, true/false для виконаних.
- `GET /api/equipment-checks/report/{item}/timeline` — усі спостереження за стабільним ID хронологічно: `ok,note,room,inspector,time`; знімки кімнат/авторів.
- Audit: `platform.equipment.report.view` (VIEW, RECOMMENDED) у контролері; **168 ON / 160 OFF**, AccessMatrix **241** (ownership 41).

### Розрахунки

- Ефективний JSONB (`COALESCE(corrected_items,items)`) розгортається в одному CTE; `lag(ok)` по всьому ID; переходи `prior IS DISTINCT FROM ok`; `faults` фільтруються за київським `[from, to+1)` **після** обчислення стану. Корекція діє на час оригіналу, перенесення не дублює події.
- `checked`/`note` — останнє спостереження; `since` — останній перехід; `ok` — поточний стан. Активні одиниці включені завжди; виведені — лише з новим випадком несправності в періоді. «Несправні зараз» рахує лише активні.
- План: дати генеруються за `equipment_check_day_history` (до першої зміни — понеділок); `next_due` — наступна дата, навіть за межами фільтра; `finish=min(to,today)`; для кожного кабінету перший `weekly` у `[due, next_due)` до `now`. У день — вчасно, пізніше — late; порожній сьогоднішній — `today`, минулий — пропущений. `extra` не закриває план. За відсутності записів журналу план порожній (без вигаданих тижнів).
- Чотири показники: несправні зараз (active && ok=false), сума faults, late, missed (!done && !today). Вони не залежать від текстового пошуку/фільтра.

### Інтерфейс

- Вкладка «Звіт керівника» лише з `HISTORY`/admin. Початковий період — перше число місяця … сьогодні за Києвом.
- Чотири картки, фільтри «Несправне зараз», «Ще не перевірене», «Усе діюче обладнання», «З поломками за період», пошук за номером/назвою/кабінетом. Картки рахуються з повного набору, не з видимого списку.
- «Історія стану» відкривається на правильний ID і робить один timeline-запит; шкала обрізана `now` і межами періоду, дати — через `dayjs.tz(..., Europe/Kyiv)`; легенда/рядки мають текстові «Справне/Несправне/Немає даних».
- План згрупований за днями; summary — «Перевірено X із Y»; кімнати: вчасно/із запізненням/очікує/пропущено.

### Докази

- `EquipmentReportIntegrationTest` **2/2**: control-подібні історії (false→false→true→false = 2; перша false до періоду = 1), corrected true замість оригінальної false, перенесення A/B без дублювання, виведений з поломкою в періоді включений, виведений без події відсутній, timeline rooms/inspector/time; план: Monday до 01.12, Sunday після, 06.12 вчасно/із запізненням/пропущено, 13.12 today, extra не закриває, період до першого запису порожній; 403 без HISTORY.
- Combined equipment suite **24/24**, common **303/0** (17 LDAP-gated skips), `ModuleBoundaryTest` **10/10**, gate **3/3**, checkstyle 0; AccessMatrix **241**, audit **168 ON**.
- UI `report.test` **14/14** (контрольний приклад **1 / 3 / 1 / 2**, фільтри, retired fault, статуси), `EquipmentReport.test` **5/5** (картки, фільтри/пошук, timeline один запит, stale report, план), `EquipmentChecks.test` **8/8**; повний Vitest **158 файлів / 1410 тестів green**, lint 0 errors (21 baseline warning), `tsc` clean, build green; OFF без `Equipment*` чанків.

### Відхилення

- Додано recommended view-подію `platform.equipment.report.view` (не було в архіві), по одній на відкриття звіту/timeline; бізнес-дані не змінюються.
- SQL використовує ін'єктований `Clock` для `today`/`now`; фоновий перерахунок не додається.
- План включає всі кімнати, як у контракті; у тестах перевіряються синтетичні кімнати, а контрольні картки — UI-фікстурою.
- Timeline використовує dayjs timezone з явним `Europe/Kyiv`; браузерний пояс не впливає.
- Повний browser/E2E 360/768/1280 — #538; фізичний друк/AD/SMTP — #539/pending manual; PG 16 — окремо.

**Commit EQ-15:** `309d9516` — `feat: add the manager equipment report and state timeline` (`Refs #534`).

## 25. EQ-16 (#535) — окремі списки отримувачів

**Статус:** PASS (API + UI + audit).

### Контракт

- `GET /api/equipment-checks/schedule/recipients` — `MANAGE`/admin; `{faults, missed, revision}`. Звичайний GET графіка адрес не містить.
- `PUT /api/equipment-checks/schedule/recipients` — `MANAGE`/admin; обидва поля й явна `revision`; порожній рядок очищає список. Повертає нормалізовані `faults/missed` і нову `recipients_revision`.
- Нормалізація: розділювачі `;`/CR/LF, trim, порожні частини пропускаються; кожен елемент перевіряється Jakarta Mail (`InternetAddress.validate`, без group/display-name/внутрішніх пробілів/коми), дедуп без урахування регістру з першим написанням і порядком, зберігання через `; `. Одна адреса може бути в обох списках.
- 400 має стабільний `code = EQUIPMENT_RECIPIENTS_INVALID` і `field = faults|missed`; помилка другого поля не змінює перше. Оновлення атомарне за `recipients_revision`; `revision`, день і час графіка не змінюються; 409 не перезаписує новіший стан.
- Audit `platform.equipment.recipients.change` у тій самій транзакції; target `EquipmentSchedule/singleton`, без адрес/запитів. **169 ON / 160 OFF** (9 equipment); AccessMatrix **243** endpoint; route registry `PUT .../recipients`.

### Інтерфейс

- Під графіком, лише для `MANAGE`/admin: «Отримувачі сповіщень», два textarea («Несправності обладнання», «Пропущені планові перевірки»), підказка про `;`/новий рядок, приклади лише з вигаданими адресами.
- `aria-invalid`/`aria-describedby`/`role="alert"` на проблемному полі; кнопка вимкнена для незміненого значення, під час запиту та після 409 до оновлення; 409 → «Оновити списки».
- Після успіху `onChanged` викликається для майбутнього preview (#536/#537); автоматична розсилка не активується, SMTP не викликається. CHECK/HISTORY не монтують секцію й не отримують адрес.

### Докази

- Backend `EquipmentRecipientsIntegrationTest` **2/2**: `A@example.org; a@example.org\r\nB@example.org; ;` → `A@example.org; B@example.org`; missed dedup; clear both; same address in both; field-specific 400 for missed then faults (first list unchanged); missing field/revision; stale 409; concurrent editors 200+409; parallel schedule PUT + recipients PUT both 200 with independent revisions; audit count +4 and no `@` in `event_payload`; CHECK/HISTORY 403, MANAGE 200.
- Combined equipment suite **26/26**, common **303/0** (17 LDAP-gated skips), `ModuleBoundaryTest` **10/10**, gate **3/3**, checkstyle 0; AccessMatrix **243**, audit **169 ON**.
- Frontend `EquipmentRecipients.test` **4/4** (payload/CRLF, field-only invalid, 409 reload, clear + load retry), `EquipmentSchedule.test` **5/5** (recipients only for canEdit), `EquipmentChecks.test` **8/8**; повний Vitest **159 файлів / 1414 тестів green**, lint 0 errors (21 baseline warning), `tsc` clean, build green; OFF без `Equipment*` чанків.

### Відхилення

- Preview листів ще не підключений (#536/#537); `onChanged` уже є точкою оновлення/позначення застарілим.
- Адреси не потрапляють ні в GET графіка, ні в audit payload; логів з адресами немає.
- SMTP-викликів немає; збереження адрес не вмикає автоматичну розсилку й не визначає адресата ручного тесту.
- Повний browser/E2E 360/768/1280 — #538; фізичний друк/AD/SMTP — #539/pending manual; PG 16 — окремо.

**Commit EQ-16:** `a80ffb46` — `feat: manage separate equipment notification recipients` (`Refs #535`).

## 26. EQ-17 (#536) — попередній перегляд листів без надсилання

**Статус:** PASS (read-only API + UI). Ручний тест одного листа — EQ-18 (#537); фактичне отримання — pending manual.

### Контракт

- `GET /api/equipment-checks/schedule/notifications?day=YYYY-MM-DD` — `MANAGE`/admin; без дати — сьогодні за Києвом. `{day, reminderAt, checkFor, faultRecipients, missedRecipients, faults, missed, applicable}`; `faults=[]` без несправностей; `missed=null` без нагадування. SMTP не викликається, бізнес-дані не змінюються.
- Fault-листи: спостереження `< початок наступного київського дня`, `COALESCE(corrected_items,items)`, `lag(ok)` за стабільним ID; переходи у false за день, де попередній стан true/відсутній; повторний false не дає нового листа; після true новий false знову дає лист. Тема містить назву; тіло — кімната/назва зі знімка, час, виконавець, опис за наявності (`pre-line`).
- Нагадування: останній день нагадування на/до обраної дати за збереженим часом; `checkFor = previousOrSame(reminderDay, checkDay)`; якщо `checkFor` раніше дати чинності — `applicable=false`, `missed=null`, fault-листи лишаються. Інакше кабінети без `weekly` від 00:00 `checkFor` до часу нагадування **включно**, у порядку ID; `extra` не закриває; один лист зі списком або null, якщо всі перевірені.
- Audit `platform.equipment.notifications.preview` (VIEW, RECOMMENDED) у контролері; **170 ON / 160 OFF** (10 equipment); AccessMatrix **244** endpoint.

### Інтерфейс

- Під графіком/отримувачами для MANAGE: «Попередній перегляд сповіщень», кнопка, дата перегляду, дата перевірки, час нагадування, обидва списки, теми й багаторядковий текст. Явно: збережений графік, автоматична розсилка вимкнена.
- Перший запит, loading, error+retry, швидка зміна дати (sequence ігнорує старі відповіді), старі листи очищаються; після зміни графіка/отримувачів відкритий перегляд позначається застарілим і пропонує «Оновити перегляд». Поля тестового адресата не було в EQ-17; його додає EQ-18 (#537).

### Докази

- `EquipmentNotificationPreviewIntegrationTest` **2/2**: synthetic набір дає **5 fault-листів** (A, E×2, B, C), перший false/repeat/true/false, correction I не дає листа, перенесений A лист показує кімнату зі знімка, наступна київська доба (00:00) не входить; **один missed-лист** з 966/967, без 964 (09:59:59) і 965 (10:00:00), 10:00:01 у 966 вважається пізнім; `extra` 967 не закриває; `applicable=false` при чинності 12-07 ховає лише missed; порожні адреси не ламають preview; 12-10 — `faults=[]`; fault-count збігається з EQ-15 report для 12-06; всі кімнати перевірені → `missed=null`; без дати — сьогодні Київ; CHECK/HISTORY 403, MANAGE 200.
- Combined equipment suite **28/28**, common **303/0**, gate **3/3**, checkstyle 0; AccessMatrix **244**, audit **170 ON**.
- Frontend `EquipmentNotificationPreview.test` **5/5** (листи/recipients/no send, stale date, error/retry, stale refresh, empty/missed/all-checked/not-applicable), `EquipmentSchedule.test` **5/5**, `EquipmentRecipients.test` **4/4**, `EquipmentChecks.test` **8/8**; повний Vitest **160 файлів / 1419 тестів green**, lint 0 errors (21 baseline warning), `tsc` clean, build green; OFF без `Equipment*` чанків.

### Відхилення

- Ручний тест листа/адресат — #537; тут немає SMTP-ін’єкції й кнопки надсилання.
- Preview не змінює бізнес-даних і доступний без поштового налаштування.
- Після зміни графіка/отримувачів перегляд лише позначається застарілим; автоматичного перезавантаження немає.
- Повний browser/E2E — #538; фізичний друк/AD/SMTP — #539/pending manual; PG 16 — окремо.

**Commit EQ-17:** `1e3b9761` — `feat: preview equipment notification letters without sending` (`Refs #536`).

## 27. EQ-18 (#537) — один підтверджений тестовий лист

**Статус:** PASS (транспортний тест). Фактичне отримання fault/missed на дозволену адресу — `PENDING MANUAL`.

### Контракт

- `POST /api/equipment-checks/schedule/notifications/test` — `MANAGE`/admin; `{day, recipient, letter:{subject,body}}`; 204 без тіла. Клієнтський текст не є джерелом: сервер перевіряє дату/адресу/лист, заново рахує preview і надсилає точний поточний fault/missed лист; розбіжність → 409.
- Валідація: одна bare-адреса (Jakarta Mail, без group/display-name/списків/пробілів/коми), дата й letter обов'язкові; 400 без відправки; 403 без `MANAGE`; 409 stale; 503 без `SPRING_MAIL_USERNAME`/компонента; 502 при помилці SMTP; 204 = сервер прийняв один лист (отримання перевіряється окремо).
- MIME: рівно один TO, без CC/BCC, `From: Superhumans · Обладнання <SPRING_MAIL_USERNAME>` (UTF-8 encoded-word), тема `[Тест] <server subject>`, plain text UTF-8, точне серверне тіло.
- Audit `platform.equipment.notification.test` (DELIVERY, BUSINESS, MANDATORY): target `EquipmentNotifications/<day>`, outcome SUCCESS/FAILURE (`MAIL_NOT_CONFIGURED`/`MAIL_DELIVERY_FAILED`), без адрес/тексту/логінів. **171 ON / 160 OFF** (11 equipment); AccessMatrix **245**; route registry POST.
- SMTP-виклик поза бізнес-транзакцією; audit пишеться після відправки fail-safe, тому успішна відправка не відкочується через аудит. Фонових/scheduled повторів немає; збереження графіка нічого не надсилає.

### Інтерфейс

- Під кожним листом «Надіслати тестовий лист» → поле однієї адреси + «Підтвердити надсилання»/«Скасувати»; до підтвердження POST немає. Під час запиту повторне підтвердження заблоковано (ref + disabled).
- Зміна дати/перезавантаження/зміна графіка/отримувачів скидає прив'язку форми й адресу; при stale кнопки надсилання вимкнені до «Оновити перегляд». 400/409/502/503 мають окремі зрозумілі тексти; 409 просить новий перегляд; 502 не стверджує, що адресат нічого не отримав, і не повторює автоматично; 204 повідомляє про приймання сервером. Адреса не зберігається в робочих списках.

### Докази

- `EquipmentNotificationMailServiceTest` **4/4**: real MimeMessage — один TO, CC/BCC null, encoded display name, `[Тест]`, точне UTF-8 тіло; invalid address shapes; missing sender 503; transport failure без повтору.
- `EquipmentNotificationTestIntegrationTest` **3/3**: fault + missed по 204 і точні MIME; 400 (null/empty/list/display-name/missing day), 403 doctor, 409 після correction на оригінальний час і підміни тіла — жодного виклику транспорту; 502 + FAILURE audit; збереження графіка й GET preview не надсилають; audit +2, payload без `@`/теми/кімнати.
- `EquipmentNotificationMailConfigIntegrationTest` **1/1**: контекст стартує без `SPRING_MAIL_USERNAME`, preview 200, POST 503, FAILURE `MAIL_NOT_CONFIGURED`, transport не викликаний.
- Combined equipment suite **36/36**, common **307/0** (17 LDAP-gated skips), `ModuleBoundaryTest` **10/10**, gate **3/3**, checkstyle 0; AccessMatrix **245**, audit **171 ON**.
- Frontend `EquipmentNotificationPreview.test` **9/9** (обидва листи, явне підтвердження, cancel, double-click, date reset, 400/409/502/503, stale, empty), `EquipmentSchedule.test` **5/5**, `EquipmentRecipients.test` **4/4**, `EquipmentChecks.test` **8/8**; повний Vitest **160 файлів / 1423 тести green**, lint 0 errors (21 baseline warning), `tsc` clean, build green; OFF без `Equipment*` чанків.

### Відхилення

- Використано тестовий транспорт (mock `JavaMailSender` + real MIME), а не локальний SMTP-сервер; фактичне отримання обох листів уповноваженим тестувальником — `PENDING MANUAL`.
- Після 204 UI повідомляє лише про приймання сервером; доставка/відкриття не перевіряються.
- 409 не показує старий лист як актуальний; потрібне нове підтвердження після reload.
- Browser/E2E 360/768/1280 — #538; фізичний друк/AD/реальний SMTP — #539/pending manual; PG 16 — окремо.

**Commit EQ-18:** `550553f1` — `feat: send one confirmed equipment test letter` (`Refs #537`).

## 28. EQ-19 (#538) — повний сценарій, ізоляція та регресії

**Статус:** автоматизована частина — PASS; фактичне AD/SMTP/фізичний друк — окремі `PENDING MANUAL`.

### Середовище

- Docker Desktop, `postgres:16-alpine` (PostgreSQL **16.16**) на `127.0.0.1:55433`; окремі БД `eq538_*` для інтеграційних перевірок, `eq538_e2e_*` для Playwright і `eq538_off_*` для OFF. Жодна робоча/чужа БД не використовувалася.
- ON-збірка `c317e8c6`: backend `:8085`, frontend preview `:5173`, `tests/mis-stub` `:9099`, Mailpit `:1025`/`:8025`.
- 9 синтетичних LOCAL-акаунтів (`APP_TEST_USERNAME1..9`), `APP_LDAP_ENABLED=false`; реальні MIS/AD/пошта не підключалися.
- `X-Equipment-Build-Sha` збігався з build SHA; змішаних ON/OFF запитів не було.

### Нові автоматизовані перевірки

- `tests/helpers/equipment.ts` — API-логін, контексти, каталог, перевірки, історія, інвентаризація, Mailpit.
- `tests/specs/equipment/equipment-access.spec.ts` — WORKER/MANAGER, окремі вкладки, повторний вхід, загальний role-грант, користувач без доступу.
- `tests/specs/equipment/equipment-checks.spec.ts` — телефон: планова перевірка з несправністю/приміткою, зміна каталогу під відкритою формою; планшет: часткова позапланова і повтор із тим самим UUID після непередбаченої відповіді; настільний ПК: журнал, виправлення з причиною, конфлікт двох редакторів, історія, друк вибраного листа й періоду, A4 PDF.
- `tests/specs/equipment/equipment-inventory-report.spec.ts` — однойменна позиція, переміщення/повернення, заміна/виведення, стабільність ID, історичний кабінет, звіт/шкала/план.
- `tests/specs/equipment/equipment-schedule-notifications.spec.ts` — окремі редактори графіка/отримувачів, відсутність надсилань при збереженні/перегляді, fault + missed листи через Mailpit, рівно один TO без CC/BCC, UI-надсилання.
- `tests/specs/equipment/equipment-api-contract.spec.ts` — матриця 21 операції для admin/manager/worker/no-access, відмова без мутацій.
- `tests/equipment-off.config.ts` + `tests/specs/equipment-off/equipment-off.spec.ts` — OFF UI/API перевірки.
- `equipment-chromium` додано в `tests/playwright.config.ts` (`workers: 1`); OFF — окремий конфіг.

### Результати

- Equipment project: **29/29** (15 setup + 14 equipment), 2.2 хв.
- Цільова регресія (login/logout/redirects/access, admin/permissions/audit, ICU doctor/nurse, prescriptions, prosthetics, responsive): **150/150**, 10.0 хв.
- Повний Playwright (спільна БД після цільового прогону): **570 тестів — 562 passed / 4 failed / 4 skipped** (34.1 хв). Падіння — залежність від порядку/даних, не регресії: 2× `nurse/order-execution` (дубль `Dobutamine` після повторного `doctor-day-flow`; у чистому цільовому прогоні проходить), `ppe-notices` (окремо на чистій БД — passed), `prosthetics-spec-verification` (потребує попереднього prosthetics-сценарію; у 150/150 проходить). Другий повний прогін на чистій БД зупинено на 172/570, бо exploratory `dashboard-table` різко сповільнив час; 2 ранні `ERR_ABORTED` у logout/role-redirects не повторилися у 150/150. Чистий equipment project — **29/29** (2.4 хв).
- Backend PostgreSQL **16.16**: `mvn test -Pintegration-test` — **450/0/15 skipped** (common 10, med 29, prosth 84, icu 327); `mvn -pl common clean verify` — **323/0/17**, branch coverage **0.4001** (excluded controller/dto/config); checkstyle 0; `ModuleBoundaryTest` **10/10**; `AuditCoverageGateIntegrationTest` **3/3**; full `mvn verify` — **BUILD SUCCESS**, unit **1635/0** (common 323/17 skip, med 254, prosth 405, icu 459/9, shift 183/4, app 11).
- 21 живa операція: матриця прав пройдена (admin/manager/worker/no-access, відмова без мутацій); 8 записувальних маршрутів і 3 читання; audit-події для всіх 11 дій (8 записувальних + 3 читання), зокрема access 18, create 6, correct 2, inventory 7, retire 2, schedule 1, recipients 1, notification.test 3; **0** payload з `@`, `[Тест]` або текстом листа.
- OFF: **PASS** — збірка без Git (`enabled=false`), core **27 changesets**, **0** equipment-таблиць/прав/колонок; `dist-off` без `Equipment*` чанків і equipment-рядків; backend `:8086` → 404 для catalog/schedule/inventory/report, 400 на grant `EQUIPMENT_CHECK`, permissions без `EQUIPMENT_*`; OFF Playwright **1/1**; Java provenance **4/4**, TS provenance **4/4**; адміністратор не бачить картки/вкладки; `main` `35fd4dad`, нових гілок немає.

### Знайдений дефект

- `equipment_item.id` у `core/025` був звичайною `nextval`-послідовністю, що порушувало `UsersIdIdentityTripwireTest` на чистій PostgreSQL 16. Додано ON-only changeset `core/033` → `GENERATED BY DEFAULT AS IDENTITY` з `setval(MAX(id))`; повний integration profile знову зелений. Коміт `c317e8c6`.
- Після #537 branch coverage `common` впала до **0.3852** (нижче 0.40). Додано unit-тести контролера/сервісу ручного листа; **0.4001**, `mvn -pl common clean verify` зелений.
- Повний `mvn verify` виявив, що `EquipmentBuildFilter` вимагав `EquipmentFeatureGate`, якого немає в `@WebMvcTest`-слайсах medication-sheet (67 errors). Конструктор тепер бере `ObjectProvider<EquipmentFeatureGate>` і за відсутності bean використовує `EquipmentProvenance.current()`; full reactor знову зелений.

### PENDING MANUAL

- Фактичне отримання fault/missed листів уповноваженим тестувальником на власну дозволену адресу — не `PASS`; автоматично підтверджено лише приймання Mailpit.
- Повторний вхід двох AD-ідентичностей і фізичний друк A4 — окремі ручні кроки #539.
- Реальні MIS/AD/SMTP, production і чужі БД не чіпалися.

### Відхилення

- Використано синтетичні LOCAL-акаунти та Mailpit замість реального AD/поштового домену.
- PostgreSQL 16 піднято в Docker Desktop; локальний PG 18 не використовувався для доказів #538.
- Сирі трас/скріншоти/PDF — у `%TEMP%/opencode/eq538-artifacts`, не в git; у репозиторії лише specs і документація.
- Push/PR/merge/CI/деплой не виконувалися; `main` не змінювався.

**Commit EQ-19:** `b9073306` — `fix: make equipment verification slice-safe`; `1a014fac` — `test: cover the full equipment scenario and OFF mode`; `24bb6dc1` — `docs: record EQ-19 full-scenario verification`.

## 29. EQ-20 (#539) — фінальна звірка, документація й приймання

**Статус:** фінальна звірка виконана; ручні AD/SMTP/фізичний друк лишаються `PENDING MANUAL`. Це не production-заява.

### Двостороння звірка

| Напрям | Результат |
|---|---|
| Старт → HEAD | `35fd4dad` → `24bb6dc1` (останній implementation/docs-коміт перед цим записом); **42** локальні коміти, усі — equipment-серія #520–#539; інших гілок не змінено |
| `git diff --name-status 35fd4dad..HEAD` | **141** файл, **+18 537 / −56**; окремо: backend main/test, 11 ON-міграцій, frontend equipment/UI, tests, docs; без staged/unstaged на момент звірки (після документаційного коміту — clean) |
| 41/41 файл архіву | Реєстр §7 (86 рядків): 41 джерельний елемент + 45 нових/допоміжних файлів; кожен має задачу, стан, тест/доказ або відхилення |
| 7 пунктів README-UA | §6: PASS з поясненням ручних залишків; пункти 5–7 мають `PENDING MANUAL` для фактичного отримання/друку |
| 11 міграцій | `023`–`033`; `033` — identity-фікс; ON 33 core changesets, OFF 27 |
| 4 коди доступу + 3 рівні | `EQUIPMENT_CHECK/HISTORY/CORRECT/MANAGE`; `NONE/WORKER/MANAGER`; matrix 40/6 |
| 21 HTTP-операція | 13 GET + 5 POST + 3 PUT; AccessMatrix **245**; 21 equipment rows; 8 записувальних з audit route registry |
| 8 записів + 3 читання audit | 11 умовних дій; **171 ON / 160 OFF**; coverage gate 3/3; 0 PII |
| 5 вкладок + адмінпанель | «Нова перевірка», «Журнал перевірок», «Обладнання кабінетів», «Графік перевірок», «Звіт керівника»; «Адміністрування → Доступ до обладнання» |
| 2 види листів | fault + missed; preview, один підтверджений тест, Mailpit TO/CC/BCC; фактичне отримання — `PENDING MANUAL` |

### Коміти за задачами

| Задача | Коміти |
|---|---|
| EQ-01 #520 | `14908534`, `06ac9b81`, `d3230052` |
| EQ-02 #521 | `e66a6bd8`, `9c5a640d` |
| EQ-03 #522 | `06067aea`, `01cc5ad6` |
| EQ-04 #523 | `b6f39fd8`, `37e7460a` |
| EQ-05 #524 | `aca43ad8`, `2e528621` |
| EQ-06 #525 | `4c1f98cd`, `521ae497` |
| EQ-07 #526 | `3c676bcc`, `e27acbb4` |
| EQ-08 #527 | `fc6a262a`, `09ed96b1` |
| EQ-09 #528 | `32910a43`, `4f8392de` |
| EQ-10 #529 | `eff45dfd`, `09377c1c`, `a0d3fa35` |
| EQ-11 #530 | `db39a612`, `490e38a4` |
| EQ-12 #531 | `daba7e2f`, `e0c548cd` |
| EQ-13 #532 | `1b18ee97`, `7aa0ef55` |
| EQ-14 #533 | `5411167a`, `bf40d2b8` |
| EQ-15 #534 | `309d9516`, `a7d294e4` |
| EQ-16 #535 | `a80ffb46`, `7cb06fa4` |
| EQ-17 #536 | `1e3b9761`, `41f1c093` |
| EQ-18 #537 | `550553f1`, `c7f94923` |
| EQ-19 #538 | `c317e8c6`, `b9073306`, `1a014fac`, `24bb6dc1` |
| EQ-20 #539 | цей docs-коміт (SHA — у GitHub-підсумку/`git log -1`) |

### Фінальні статуси

| Статус | Пункти |
|---|---|
| **PASS** | #520–#537; автоматизована частина #538; PostgreSQL 16 integration 450/0/15; full `mvn verify` 1635/0; equipment E2E 29/29; targeted 150/150; OFF 1/1; AccessMatrix 245; 11 audit actions; main незмінний |
| **PENDING MANUAL** | фактичне отримання fault/missed листів; повторний вхід двох AD-акаунтів; фізичний друк A4 |
| **FAIL** | немає в межах погодженого обсягу; 4 падіння повного локального прогону пояснені порядком/даними, не регресіями |
| **SKIPPED** | 17 LDAP-gated unit/інтеграційних, 4 Postgres-gated shift-handover, 9 ICU pre-existing skips; exploratory full-suite skips |
| **BLOCKED** | немає; ручні зовнішні кроки не блокують код |

### Відкладений обсяг

- Автоматична розсилка fault/missed, планувальник листів, запобігання повторам автоматичних листів, журнал результатів автоматичної доставки та retry-політика — **не реалізовано** і не входить у #519.
- Ручний тест надсилає рівно один лист за одну явну дію; автоматичних повторів немає.

### Безпека й ref-інваріанти

- Лише `refs/heads/feature-equipment-checks` отримав робочі коміти; `main` — `35fd4dad`, нових гілок немає; push/PR/merge/rebase/CI/деплой/публікація артефактів не виконувалися.
- Production, real MIS, corporate AD, real mail і спільні БД не чіпалися. Тимчасові PG16/Mailpit/backend/frontend/MIS stub зупинені; `dist-off` видалений.
- Повернення до вихідного стану: гілка `main` незмінна; локальні equipment-коміти можна прибрати лише за рішенням власника; БД — нові `eq538_*`, старі не мігрувалися.

**Останній implementation SHA:** `24bb6dc1`; фінальний docs-коміт EQ-20 додається після цього запису (його SHA — у підсумку для власника, без переписування історії).

## 30. Наступні кроки

1. Ручні AD/SMTP/друк — `PENDING MANUAL`; після підтвердження оновити #519/#539. Epic #519 закривається лише з явним підтвердженням власника.