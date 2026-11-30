# AC-01…AC-40: матриця фактичних доказів

> **Застаріло з 2026-11-30.** ICU-епізоди виключено з «Передачі зміни»; довідник `GET /api/handovers/departments/{id}/episodes`, episode-картки, episode-PPR, episode-завдання й episode-джерела видалено. Єдине джерело — листки лікарських призначень. Див. AGENTS.md, запис за 2026-11-30. Матриця лишається історичним зрізом.

Джерело: `Supercare_Shift_Handover_Full_Plan_UA.md`, §17.
Це **не** підписане приймання. Наявність unit-тесту не означає, що критерій повністю доведений у production.

Позначення: `PARTIAL` — є код/локальні докази, але не всі рівні перевірки;
`GAP` — відома функціональна прогалина; `NOT_VERIFIED` — немає достатнього доказу.
Скорочення тестів нижче — назви класів у `backend/shift-handover/src/test/java/`.

| AC | Фактичні докази / прогалина | Статус повного приймання |
|---|---|---|
| 01 | Unique department/date; `HandoverPostgresTest`; локальний HTTP harness двома незалежними сесіями одночасно створює передачу: рівно один `200`, один `409 VERSION_CONFLICT`, в архіві одна передача. Браузерний конкурентний сценарій не потрібен для цього критерію. | PARTIAL |
| 02 | `HandoverExtendedSourceTaskTest.explicitPprIncludesEpisodeOnceAndRemovalPreservesCardAndEvidence`; ручне явне ППР, перевірка активного епізоду. | PARTIAL |
| 03 | Replay PPR та stale source version; `HandoverExtendedSourceTaskTest.sourceRedeliveryIsIdempotentAndActualScopeRequired` перевіряє повтор, конфлікт payload/причини/status і незмінність оригіналу. Потрібна окрема конкурентна перевірка PPR на цільовій PostgreSQL 16. | PARTIAL |
| 04 | Зняття не видаляє картки/події; episode version guard. Повний workflow автоматичної виписки/переведення не доведений. | PARTIAL |
| 05 | Сервер додає non-PPR картку з причиною `TASK` і не змінює ППР; UI має фільтр «ППР» / «Інші питання» (`HandoverPatients.test.tsx`), який не створює переглядів. Повний браузерний цикл із реальним backend ще потрібен. | PARTIAL |
| 06 | `HandoverServiceTest`, `HandoverPostgresTest`: freeze, автор, час, заборона прямого редагування. | PARTIAL |
| 07 | Browser `working-ui.spec.ts`, `HandoverPatients.test.tsx`: відкриття не створює review; `handover-browser-e2e.cjs` на реальному backend відкриває поточну передачу та приймає її в UI. | PARTIAL |
| 08 | `HandoverManualClinicalTest.everyCardRequiresActualAcceptingActorsExplicitReviewAndUnreviewBlocksAcceptance`. | PARTIAL |
| 09 | Prototype/browser фільтр окремий від глобального server guard. Потрібний повний HTTP/UI сценарій. | PARTIAL |
| 10 | Manual/Postgres lifecycle; HTTP harness — два cookie-сеанси, ручне джерело, acknowledge, два confirmations; `handover-browser-e2e.cjs` виконує source acknowledgement і прийняття **в реальному браузері** проти реального backend/БД. Клінічне приймання ще потрібне. | PARTIAL |
| 11 | `HandoverServiceTest.unassignedActorsAndStaleCommandsAreRejected`; локальний HTTP harness відхиляє accept від здаючого без зміни стану. | PARTIAL |
| 12 | Локальний HTTP harness: return створює revision 2, confirmation revision 1 залишається в історії; для повторного submit потрібна нова ручна атестація, для accept — новий source acknowledge. Окремий сценарій повторного перегляду карток у браузері ще потрібен. | PARTIAL |
| 13 | `HandoverExtendedSourceTaskTest.newPprAfterSubmitBlocksOldCompositionAndAppearsOnlyInNewRevision`: ППР після submit видимий у новій редакції, старий склад не переписано. Суттєвість тепер вирішує явне правило; для `PPR_ADDED`/`PPR_REMOVED` діє нормативний `PLAN_BASELINE`, який відділення може перекрити (`HandoverStatisticsTest.planBaselineCoversExplicitPprOnlyAndDepartmentRuleOverridesIt`). Повний браузерний сценарій ще потрібен. | PARTIAL |
| 14 | `HandoverRecipientPostgresTest`, concurrent accept ядра; на **PostgreSQL 16.16** opt-in тест довів, що з двох одночасних accept рівно один завершується, другий отримує конфлікт, і лишаються рівно 2 confirmations. | PARTIAL |
| 15 | Persisted command replay, audit rollback, exact request keys; локальний HTTP harness повторює accept тим самим ключем і звіряє один результат та рівно два confirmations. | PARTIAL |
| 16 | Frozen/core/amendment tests; UI actions based on allowedActions. | PARTIAL |
| 17 | Amendment lifecycle tests, окремі status/version/author/reason; локальний HTTP harness проходить create→submit→acknowledge двома особами, перевіряє автора/підтверджувача й явне включення в підтверджений звіт. Браузерний цикл амендментів ще потрібен. | PARTIAL |
| 18 | Локальний HTTP harness: no-show залишає `AWAITING_ACCEPTANCE`, фіксує виняток і блокує accept; зовнішня ескалація не налаштована, доставку не підтверджено. | PARTIAL |
| 19 | Локальний HTTP harness: manager у відділенні перепризначає приймача, старий більше не може accept, новий окремо підтверджує джерело; `assignmentEpoch` зростає. Окремий сценарій нових переглядів карток із новим приймачем ще потрібен. | PARTIAL |
| 20 | Administrative grant policy, expiry/revocation tests. Потрібна рольова HTTP перевірка. | PARTIAL |
| 21 | Stable task IDs, explicit next-shift link/request replay, UI вибір завдань. | PARTIAL |
| 22 | Завдання не завершуються при прийнятті; task snapshots окремі. | PARTIAL |
| 23 | `HandoverClinicalContentTest` перевіряє структуровані поля реконструкції, фактичний моніторинг і явний результат/причину відсутності спільного огляду; є UI й PDF-вивід. Клінічне погодження, перевірка реальних джерел та повний E2E відсутні. | PARTIAL |
| 24 | `HandoverClinicalContentTest` перевіряє структуровані план/погодження, дату, ETA або явне UNKNOWN, підготовку, супровід, питання та відповідального; є UI й PDF-вивід. Клінічне погодження й повний E2E відсутні. | PARTIAL |
| 25 | DailyShift half-open contract; статистичні джерела/дедуп меж не покриті повністю. | PARTIAL |
| 26 | `DailyShiftTest`, Europe/Kyiv, 23/25-hour DST. Browser/server нічний сценарій ще потрібен. | PARTIAL |
| 27 | `HandoverStatisticsTest` + `HandoverMeetingSummary.test.tsx`: 8 показників §9.3 мають `status`/`source`/`unit`/`asOf`; недоступне джерело → `value=null` + `UNAVAILABLE`, невідоме правило → `RULE_NOT_CONFIGURED`, не `0`. Явний ручний резерв фіксується лікарем із `MANUAL_ATTESTED`, реальним `authorId`, `provenance`, причиною та replay; технічний адміністратор отримує `403`. Реальні автоматичні джерела госпіталізацій/виписок/переведень ще не підключені. | PARTIAL |
| 28 | Локальний HTTP harness проводить порожню передачу через явне `noIssues`, ручне джерело й acknowledge до двох особистих confirmations; це синтетичний сценарій, не клінічне підтвердження відсутності проблем. | PARTIAL |
| 29 | Service scope/version/episode guards; локальний HTTP harness відхиляє чужі відділення/епізоди й редагування сторонніми; PostgreSQL 16 довів trigger-заборону update/delete доказів і підміни confirmation. Браузерна матриця ще потрібна. | PARTIAL |
| 30 | **N/A — рішення власника 28.11.2026:** ADMINISTRATOR має повний доступ без грантів; вихідна вимога AC-30 (технічний адміністратор без клінічного доступу) скасована. Лікар усе ще обмежений своїм відділенням/призначенням, завідувач — своїм відділенням. | N/A |
| 31 | Локальний HTTP harness перевіряє **природно прострочений** підписаний JWT: accept з ним → 401, стан і кількість confirmations не змінилися, повторний login показує фактичний стан. Також перевірено відкликаний через logout cookie. Браузерний сценарій із реальним очікуванням expiry не потрібен. | PARTIAL |
| 32 | Snapshot/frozen revision/PDF bytes immutable; report tests. Потрібний реальний identity-change сценарій. | PARTIAL |
| 33 | Експорт приймає явні revision/amendments і не залежить від UI-фільтрів; локальний HTTP harness перевіряє архівний фільтр статусу й незмінний revision. Повний браузерний PDF round-trip ще потрібен. | PARTIAL |
| 34 | Кирилиця та довгі тексти: `HandoverReportServiceTest.longConfirmedReportPaginatesWithoutEmptyPagesOrTruncatedText` перевіряє багатосторінковість, відсутність порожніх сторінок, збереження понад 50 повторів довгого тексту і нумерацію; чернетковий PDF пройшов витяг кириличних маркерів. Повний візуальний print-доказ ще потрібен. | PARTIAL |
| 35 | `POST /handovers/{id}/reports/draft-preview?revision=N` + кнопка «Друкувати чернетку (не прийнято)». `HandoverReportServiceTest.draftPrintIsExplicitlyUnconfirmedAndNeverPersistsAConfirmedReport` доводить видимий текст «ЧЕРНЕТКА», «НЕ ПРИЙНЯТО», «НЕ ПІДТВЕРДЖЕНО», відсутність артефакту/сповіщення, `REPORT_DRAFT_PRINTED` і відмову `409` для підтвердженої редакції; HTTP harness перевіряє заголовок `X-Handover-Document-Status: DRAFT_NOT_ACCEPTED`. Візуальний print/PDF-доказ ще потрібен. | PARTIAL |
| 36 | Оригінальний PNG окремим link; повна перевірка масштабування/закриття на пристроях не завершена. | PARTIAL |
| 37 | Optimistic versions, stale command/service tests; реальний multi-session browser сценарій потрібен. | PARTIAL |
| 38 | Outbox PENDING/FAILED, test transport, підтвердження не перекласифіковується як delivery. Реальний transport не налаштований. | PARTIAL |
| 39 | Append-only PostgreSQL triggers, canonical history, audit failure rollback; на PostgreSQL 16.16 повторне застосування міграцій і trigger-заборона update/delete пройшли; HTTP harness бачить у локальній історії `SUBMIT` і `REPORT_DRAFT_PRINTED` без вигаданого `REPORT_GENERATED`. Повний браузерний цикл аудиту ще потрібен. | PARTIAL |
| 40 | Серверний архів із фільтрами/пагінацією і справжнім статусом без auto-close; `HandoverQueryServiceTest.unfinishedPastHandoverStaysVisibleWithItsTrueStatusAndIsNeverAutoCompleted` + HTTP harness (`status=AWAITING_ACCEPTANCE`). Браузерний архівний сценарій ще потрібен. | PARTIAL |

## Додатково #485–#487 (28.11.2026)

- Статуси передачі українською в UI/архіві/фільтрі/PDF; wire-коди не змінені.
- `GET /api/handovers/departments/{id}/doctors` і `/episodes` — read-only довідники; лікар бачить лише своє відділення, адміністратор — будь-яке; чуже відділення → `404`.
- На `/shift-handover` немає полів ручного вводу ID/UUID: створення, ППР, ручна картка, перепризначення, наступна зміна, завдання й архів використовують dropdowns.
- Назви відділень — з реєстру `handover_departments`; UUID у списку не показується, «ви член» прибрано. Локально: «Хірургія», «ICU (інтенсивна терапія)» (підвідділ Хірургії), «Реабілітація».
- Докази: `HandoverDirectoryServiceTest` 5/5, backend 132 тести, Vitest 1193, hermetic UI 6/6, full-stack browser PASS, HTTP harness PASS.

## Послідовність наступних гейтів

1. Закрити решту `PARTIAL`: браузерний E2E повного циклу (return/no-show/ammendment/архів), візуальний print/PDF і контраст.
2. Клінічне приймання уповноваженими людьми на синтетичних даних, погодження D-07/D-10 і реальних джерел статистики.
3. Фактичні backup/restore та пілот одного відділення.
4. Лише після записаних результатів — рішення про production rollout.

PostgreSQL 16.16 уже перевірено локально в ізольованому контейнері (див. verification-документ).

Не змінювати статус на PASS за наявність лише коду, документа або mock-сценарію.


## 29.11.2026 — повна функціональна відповідність пам’ятці

Реалізовано G1–G12: нарада з доступом медсестри, структуровані 2.2–2.4, норматив реконструктивного моніторингу й ескалація перфузії, ризики та автоперенесення завдань, видима ескалація неприбуття, брифінг приймаючого, мінімальні поля для стабільного пацієнта, повний український PDF і наскрізний E2E.

Докази:

- Backend shift-handover: **25 класів / 136 тестів, 0 failures**; checkstyle 0.
- PostgreSQL opt-in: **4/4**; 54 changesets (H2 43).
- Frontend: **140 файлів / 1200 тестів**; 	sc -b, pm run lint, pm run build — зелені.
- Playwright handover-ui: **7/7**, включно з повним алгоритмом.
- Production, real MIS і LDAP не змінювалися.


## 29.11.2026 — Варіант A: джерело передачі — ЛЛП

Передача зміни переведена з ICU-епізодів на активні листки лікарських призначень. У списку відділень лише «Хірургія» (MIS 19) і «Реабілітація» (MIS 37); ICU не має листків у ЛЛП і не вибирається. PPR, картки, завдання та знімок призначень прив’язані до prescriptionListId. Жодного вигаданого MIS-ID для ICU немає.

Докази: backend unit 136/0, medication-sheet unit green, PostgreSQL 4/4 (54 changesets, H2 43), Vitest 140 файлів / 1200 тестів, Playwright handover-ui 7/7, tsc/lint/build — зелені.
