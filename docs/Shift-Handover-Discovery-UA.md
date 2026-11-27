# Передача чергування — фактична карта інтеграцій і реєстр рішень

**Issue:** #477 (HO-01, підготовка HO-02). **Дата:** 26.11.2026.
**База огляду:** `d5548b55b5271d3daa809be2518eb5759bd2d9ef`.
**Статус:** технічна інвентаризація та часткове погодження власником 27.11.2026;
повне клінічне погодження НЕ виконане.

Джерело: [Supercare_Shift_Handover_Full_Plan_UA.md](Supercare_Shift_Handover_Full_Plan_UA.md),
v1.0. Цей звіт не змінює вимог джерела й не замінює його. Поточна
фаза не додає runtime-код, міграції, права або production-налаштування.

## 1. Межі перевірки та джерела

Переглянуто Java/TypeScript джерела й архітектурні правила. Жива БД,
MIS, LDAP, SMTP та production не опитувалися. Відсутність моделі нижче
означає «не знайдено у перевірених application sources», а не доказ
відсутності процесу в лікарні. Жодні секрети чи медичні записи не читалися.

Знайдені локальні джерела (SHA-256):

| Ресурс | SHA-256 |
|---|---|
| `docs/Supercare_Shift_Handover_Full_Plan_UA.md` | `766F030290A8F854E215531E0BAEAEA1CFE8C1149DDADACC0A1C69391D5BA4CA` |
| `docs/Алгоритм_передачі_чергування_лікарями.png` | `8815B68BAA203A285AF356159A11D4052C02F370D443214D2E0E4248BB481741` |
| `docs/Передача_зміни_приблизний_візуал.png` | `C98910BD8D9955EEFB88D74A02D72254CA57D2D71D87DBE115363B6D2DFE1A7D` |

Наявність PNG перевірено, їх візуальну відповідність S2/S3 ще не прийнято.
План на момент початку роботи — untracked; GitHub-посилання з issues
на `blob/main/docs/...` не є доказом його публікації. Перед handoff слід
включити погоджені джерела в контроль версій/доступний власнику артефакт.
Оригінальні файли не змінювались. S1 і первинне ТЗ мають обмеження
достовірності з §1 плану; отримання файлу за зовнішнім посиланням не перевірялося.

## 2. Фактична технічна карта

Шляхи Java в таблиці відносні до `backend/`.

| Область | Фактичний код / контракт | Висновок і прогалина |
|---|---|---|
| ICU-епізод | `icu-chart/src/main/java/com/superhumans/icu/entity/Episode.java`; таблиця `episodes`; `/api/episodes`, `/{id}`, `/{id}/clinical-days`, `/{id}/close`, `/{id}/archive` | UUID епізоду й hospitalization; `patientId: Long`, `departmentId: UUID`; admission/discharge — `LocalDateTime`; ward/bed і attendingDoctorId. Не є універсальним журналом MIS-перебувань |
| Листок | `medication-sheet/src/main/java/com/superhumans/medicationsheet/entity/PrescriptionList.java`; `prescription_lists`; `frontend/src/api/medication.ts` | `patientId: Long`, `hospitalizationId: UUID`, `departmentId: Long`. Прямого FK/поля `episodeId` немає. Не можна обирати «перший листок пацієнта» як доказ відповідності епізоду |
| MIS/локація | `common/src/main/java/com/superhumans/mis/MisService.java`, `mis/dto/PatientDTO.java` | Поточний roster: patientId, числовий departmentId, room, bed, doctorName, patientStatus. Немає в DTO episode/hospitalization ID, transfer event-time або watermark. doctorName не є авторизованим призначенням користувача |
| Відділення/статистика | `icu-chart/src/main/java/com/superhumans/service/DepartmentService.java`; `/api/department/stats`, `/patients` | UUID-фільтр епізодів; деякі підрахунки глобальні, `totalBeds=12`. Не використовувати існуючі stats як статистику вихідної зміни без нового контракту |
| Користувачі/ролі | `common/src/main/java/com/superhumans/entity/core/User.java`; `service/PermissionService.java`; `config/ClinicalSecurityRules.java` | Є LOCAL/LDAP, ролі та матриця. У User немає department membership, розкладу чи делегування HOD. Роль DOCTOR/HOD не доводить призначення на конкретну зміну |
| Клінічний доступ | `common/src/main/java/com/superhumans/config/ClinicalSecurityRules.java` | Поточні URL ceilings на ролях/модульних permissions. Не є об'єктною перевіркою відділення/епізоду для майбутніх handovers; потрібен окремий серверний scope |
| Призначення | `icu-chart/src/main/java/com/superhumans/icu/entity/MedicalOrder.java`, `OrderExecution.java`; medication-sheet entities/services | ICU orders пов'язані з clinical day; медичний листок має іншу модель doses/day parts. Не трактувати будь-яку дозу як загальне клінічне завдання |
| Результати/моніторинг | `icu-chart/src/main/java/com/superhumans/icu/entity/LabResult.java`, `HourlyRecord.java`, `PatientStateAssessment.java` | Локальні записи clinical day; LabResult має measuredAt. Не доводять повноту всіх консультацій/обстежень відділення; одиниці, актуальність і пороги погодити |
| Загальні завдання/консультації/евакуації | Пошук application entities/services | Не знайдено універсальної моделі Task, Shift, Handover або PatientRiskFlag. Не використовувати prosthetics StepExecution як клінічний task |
| Версії/помилки | `common/src/main/java/com/superhumans/entity/base/BaseEntity.java`; `exception/GlobalExceptionHandler.java` | Існує optimistic version і стандартні помилки/correlation. Потрібен окремий durable request-key контракт; наявна ідемпотентність окремих методів не замінює replay result+payload conflict |
| Аудит | `common/src/main/java/com/superhumans/audit/DomainAuditEmitter.java`, `AuditOutboxJdbcStore.java`, `AuditActionCatalog.java`; `service/AuditEventRelay.java` | Є canonical audit/outbox. `DomainAuditEmitter` ковтає RuntimeException й пропускає read-only транзакцію: простий emit НЕ доводить обов'язкову атомарність confirmation+audit з §13 |
| Транзакції | `common/src/main/java/com/superhumans/config/multidb/MultiTransactionConfig.java` | Chained manager прямо НЕ 2PC. Commit може бути частковим між БД. Для confirmations, idempotency, audit і notification outbox потрібна локальна атомарна межа; не обіцяти атомарність ICU+MED через chained manager |
| PDF | `medication-sheet/src/main/java/com/superhumans/medicationsheet/pdf/PrescriptionPdfService.java`; ICU `service/PdfGeneratorService.java`; `common/.../util/PdfFonts.java` | Є локальний PDF та шрифти; потрібен окремий renderer із frozen revision, не виклик генератора поточного медичного документа |
| Повідомлення | `icu-chart/src/main/java/com/superhumans/service/EmailService.java`; `prosthesis-manufacturing/src/main/java/com/superhumans/prosthesismanufacturing/notification/` | Є SMTP/спеціалізована prosthetics outbox-модель; це не погоджений handover-канал. Не залежати від іншого feature-модуля, не ототожнювати event queued з delivered |
| Frontend | `frontend/src/App.tsx`, `services/AuthContext.tsx`, `api/medication.ts`, `pages/prescription/PrescriptionDetailPage.tsx`, `components/ui/`, `lib/printPdf.ts` | Є маршрути/ролі/API/примітиви/друк. Handover API, route, view та review-progress відсутні; додати без PHI у browser storage |
| Межі модулів | `app/src/test/java/com/superhumans/architecture/ModuleBoundaryTest.java`; `frontend/.oxlintrc.json` | MED не може імпортувати ICU чи інший feature. Місце модуля й read-contracts треба визначити до імплементації, не створювати cross-feature repository imports |

## 3. Контракти джерел — що поки не можна гарантувати

- **Ідентичність:** потрібен перевірений mapping ICU UUID department ↔ MIS/MED Long
  department та hospitalization/episode ↔ prescription list. Без mapping відмовляти
  в автоматичному зв'язуванні; не виводити з ПІБ, doctorName чи порядку рядків.
- **Час/статистика:** roster дає поточний стан, не історію подій. Admission/discharge
  локального ICU не охоплюють гарантовано все відділення. Для кожного показника
  потрібні event ID, clinical event time, received time, corrections/cancellations,
  timezone і watermark; інакше unavailable/погоджений ручний резерв, не нуль.
- **Авторизація:** потрібні department membership, assignment та authority/delegation
  зі строком дії. Самої ролі HOD/DOCTOR недостатньо для вимог §5.
- **Узгодженість:** зовнішні MIS reads лише read-only; не додавати write API.
  Source watermark/latency не можна вигадати. Polling/recheck перед submit/accept
  мусить мати контракт запізнілих подій й pending changes.
- **Надійність:** загального idempotency request store і handover delivery channel
  не знайдено. Audit emitter best-effort потребує окремого рішення для обов'язкового
  журналу підтверджень. Локальний outbox і event catalog перевіряти негативними тестами.
- **Клініка:** ППР, S2-секції, процедури/консультації, евакуації й реконструктивний
  контроль не можна вивести з наявних довільних notes/ATC/категорії ліків.

## 4. Інваріанти й терміни для погодження

Базовий контракт джерела: Handover — передача між змінами одного відділення;
ключ — incoming shift; outgoing shift визначає звітний інтервал `[start,end)`.
Revision — повний історичний зміст; Review — явний перегляд конкретної картки
конкретним приймачем; Confirmation — особиста дія щодо всієї revision; Amendment —
окреме доповнення завершеної передачі; Task — жива дія зі стабільним ID, snapshot
не новий task; ППР — ознака епізоду, не довічного пацієнта.

Дві різні особи, одна revision; немає підтверджень на пацієнта, auto-review,
масового обходу або адміністративного підпису за іншого. Знімок незмінний уже від
submit. Немає auto-complete за таймером/датою; прийняття не виконує задачі.
Порожнє не означає «питань немає»; unavailable не означає 0. Нові суттєві дані
не можуть непомітно обійти accept. КЕП, клінічний ШІ та автоматичні призначення
поза обсягом; S2 не джерело автоматичного лікування.

Ці положення відтворюють план, але не означають клінічного погодження відкритих D-рішень.

## 5. Реєстр рішень до відповідної фази

Погодження власника від 27.11.2026 наведені в §5.1. Решта пунктів лишається
OPEN; погодження архітектурної бази не є погодженням усіх клінічних правил.
Власники задані ролями; конкретних відповідальних призначає замовник.

| ID | Рішення / запропонована база | Власник | Строк / блокована фаза |
|---|---|---|---|
| D-01 | Точні зміни, зона, добові/нерегулярні інтервали; incoming shift, Europe/Kyiv | Керівник відділення | До моделі розкладу (#479) |
| D-02 | Джерело основного/тимчасового assignment; розклад або явне уповноважене призначення; department/episode mapping | Керівник + власник системи | До прав/confirmations (#479) |
| D-03 | Потрібність КЕП і формальний статус; база — особиста автентифікована дія, не КЕП | Власник процесу + юридична/документаційна функція | До затвердження форм звіту (#482) |
| D-04 | Співавторство; база — ППР у листку, передачу редагує outgoing | Клінічний власник | До API редагування (#479) |
| D-05 | Кожна картка переглядається особисто, без масового обходу | Клінічний власник | До UX-приймання (#478) |
| D-06 | Додаткові не-ППР картки за суттєвими питаннями S2 | Клінічний власник | До алгоритму складу (#480) |
| D-07 | ПІТ/ВАІТ — конкретні локації, окремі джерела/показники | Клінічний власник + аналітик | До статистики (#480) |
| D-08 | Пороги, визначення післяопераційної доби, винятки огляду; тільки чинні протоколи/призначення | Клінічний власник | До клінічних правил (#480) |
| D-09 | Джерела tasks/евакуацій/консультацій, мінімальна модель/ручні резерви | Власники інтеграцій | До етапу 3 (#480) |
| D-10 | Суттєві зміни, допустима затримка; ППР/значущі задачі блокують stale accept | Клінічний власник + технічний керівник | До confirmations (#479) |
| D-11 | Доступ до аудиту, retention, export; мінімальні права, не безстрокове зберігання | Власник даних/безпеки | До production (#484) |
| D-12 | Канали, строки ескалації, overdue; чинні канали + фактичне повідомлення за S2 | Керівник відділення | До пілоту (#483) |
| D-13 | Повторна передача після temporary accept; нова подія, не зміна старого recipient | Керівник відділення | До запуску no-show (#479/#484) |
| D-14 | Downtime fallback, пізнє внесення без підроблення timestamps | Керівник + підтримка | До пілоту (#483) |
| D-15 | Шаблон звіту/підсумки/формат/retention PDF; frozen revision + amendments | Клінічний власник | До етапу 5 (#482) |

Розміщення handover data, однобазову атомарність та міжмодульні read-contracts
погоджено власником у §5.1. Не обирати БД
лише тому, що екран відкривається з листка призначень.

### 5.1. Рішення власника — 27.11.2026

Підстава: явне погодження запропонованої архітектурної бази в діалозі,
вибір добових змін, уповноваженого заступника та хірургічного відділення;
окреме уточнення власника: «8:00 — початок добової зміни; Часова зона Europe/Kyiv».
Цей підрозділ уточнює статус рядків реєстру вище, не змінюючи вихідний план.

| Пункт | Погоджений контракт | Статус / залишок |
|---|---|---|
| D-01 | Добова зміна: 08:00 локальної дати → 08:00 наступної календарної дати, `Europe/Kyiv`; звітний інтервал `[start,end)`, ключ передачі — incoming shift | Погоджено |
| Модуль / дані | Окремий backend-модуль `shift-handover` та окрема БД; не вкладати домен у ICU/MED | Погоджено; технічні назви datasource/changelog уточнюються при реалізації |
| Атомарність | Редакція, особисте підтвердження, durable idempotency key та обов'язковий audit-outbox — одна локальна транзакція; помилка запису аудиту скасовує підтвердження; доставка до центрального аудиту асинхронна | Погоджено; chained manager не використовується як гарантія атомарності |
| Read-контракти | Явні міжмодульні read-контракти, без чужих repository imports/cross-DB FK; MIS/AD read-only | Погоджено |
| Ідентичність | Явний mapping відділень та госпіталізацій/епізодів із листками; неоднозначність блокує автоматичне зв'язування | Принцип погоджено; конкретні mapping/ідентифікатори ще не перевірено |
| D-02 | Локальний реєстр належності до відділення та явних shift assignments; завідувач або явно уповноважений заступник свого відділення призначає основного/тимчасового лікаря; роль сама собою недостатня | Модель погоджено; конкретні користувачі, bootstrap повноважень і порядок/строки делегування ще відкриті |
| D-04 | Редагує призначений outgoing-лікар, без співавторства в передачі; ППР — у листку | Погоджено в межах запропонованої бази |
| D-05 | Incoming особисто переглядає кожну картку, підтверджує всю редакцію; без масового обходу чи підпису за іншого | Погоджено; UX-приймання ще не виконано |
| D-10 | Серверна повторна перевірка доступних версій перед submit/accept; зміни ППР, складу або переданого клінічного змісту блокують старе прийняття, потрібні нова здача й перегляд; unavailable не означає відсутності змін | Принцип погоджено; допустима затримка, version/watermark контракт і політика недоступності ще відкриті |
| Пілот | Хірургічне відділення | Погоджено; конкретні ICU UUID / MIS-MED Long перевірити окремо, не вгадувати |

Технічний наслідок D-01: межі обчислюються за календарною датою в IANA-зоні,
а не додаванням фіксованих 24 годин до UTC instant. При DST тривалість між
двома локальними 08:00 може становити 23 або 25 годин; клінічний час події
порівнюється з конкретними instant-межами. Не застосовувати naive-local контракт
часу доз до моделі змін. Тести мають покривати обидва переходи DST і подію точно
на кінцевій межі (належить наступній зміні).

Не погоджені цим рішенням: D-03, D-06…09, D-11…15; числові пороги свіжості,
технічні mapping, конкретні відповідальні та операційний порядок делегування.
Пропозиція про запис делегування зі строком дії та аудитом ще потребує окремого
підтвердження; вибір заступника не означає автоматичного надання прав будь-якому HOD.

## 6. Уточнений backlog і покриття

| Issue | HO | Обов'язковий результат / додана залежність |
|---|---|---|
| #477 | HO-01, підготовка HO-02 | Ця карта + погодження D; технічний огляд не закриває clinical sign-off |
| #478 | HO-02 | UX усіх SC-01…08, S2/S3, states/errors/empty/conflicts; D-05 до приймання |
| #479 | HO-03/04/05/10/14 | Схема/час/assignment/object access; D-01/02/04/10 і рішення атомарності до реалізації |
| #480 | HO-06/07/08/09 | ППР/склад/секції/tasks/stats; mapping та D-06…09, event freshness |
| #481 | HO-11/12 | UI всіх ролей, global progress, return context, memo; backend і UX передумови |
| #482 | HO-13, решта HO-14 | Архів, immutable PDF/print, amendments, delivery visibility; D-03/15 |
| #483 | HO-15 | Усі AC-01…40, §17.1, клінічне приймання/пілот; D-12/14 |
| #484 | HO-16 | Backup, feature flag, інструкції, read-preserving fallback; D-11 і всі launch-рішення |

Матриця джерел: S1 — одиниця передачі/дві особи/ППР/незмінність/звіт/аудит;
S2 — нарада, увага, позапланові призначення, обстеження, процедури, евакуація,
реконструкція/огляд, tasks, no-show, завершальний checklist; S3 — компонування,
header/timer/list/card/search/filters. Повна трасованість — §20 плану; усі рядки
перевірити в #483, не скорочувати до самого набору AC.

## 7. Готовність фази 0

- Технічна карта та критичні прогалини зафіксовані.
- Реєстр D-01…15 заведено; часткові погодження від 27.11.2026 — §5.1.
- Критерій виходу #477 **ще не досягнуто**: не перевірені конкретні
  assignment/department mapping, детальні правила свіжості й відповідальні власники.
- Наступний безпечний крок: відповіді власника на D-01/02/04/05/10 та
  закриття залишків D-02/D-10; межу модуля/даних та D-01/04/05 вже погоджено.
  UX можна готувати з явно позначеними
  відкритими параметрами. Не запускати міграції чи production до погодження.
