# ЛЛП у моноліті — локальна репетиція

Це ізольована перевірка сховища зі штучними даними. Профіль Spring `llp-mssql-lab` призначений лише для лабораторних прогонів. Звичайний застосунок використовує SQL Server для ЛЛП завжди — локально це Docker, у production — реальна МІС через збережені `APP_MIS_DB_URL`, `APP_MIS_DB_USERNAME`, `APP_MIS_DB_PASSWORD`; core, ICU, prosth і handover залишаються на PostgreSQL. Використовуйте окремий тестовий процес. Не запускайте звичайний застосунок із робочими параметрами інших модулів під час цієї репетиції.

Перевірений локальний образ має версію `16.0.4335.5`, compatibility level 160, collation `SQL_Latin1_General_CP1_CI_AS`, READ_COMMITTED_SNAPSHOT вимкнено. У llp_test дозволено INSERT у prescription_lists, відсутні ALTER схеми, CREATE TABLE і UPDATE журналу версій. Ці значення стосуються лише LLPLab. Параметри корпоративного SQL Server ще потрібно звірити з DBA.

## Ручний імпорт у локальній LLPLab

Команда `node docker/mssql/lab.cjs init` також встановлює журнал імпорту й порожні таблиці старого формату. Для вже ініціалізованої LLPLab v4 достатньо `node docker/mssql/lab.cjs legacy-init`. Команда додає відсутні таблиці й права llp_test без перенесення даних. Обидві команди перевіряють маркер синтетичної бази.

Для прикладу виконайте `node docker/mssql/lab.cjs legacy-demo`. У старому форматі з’явиться один закритий тестовий листок №900001 для пацієнта №10101. Повторний запуск не дублює його. У вкладці «Імпорт ЛЛП» перевірте ID листка 900001, ID пацієнта 10101 і всю історію. Після підтвердження перенесений запис позначається як пропущений при повторному перегляді. Реальних листків МІС у цьому стенді немає. Не використовуйте команди лабораторії на інших базах.

## Вимоги

Docker Desktop з Linux Engine, контекст `desktop-linux`, архітектура amd64, Compose v2+, Node.js 22+, PowerShell 7, JDK 25, Maven. Локальні порти 11433 та 15433 мають бути вільними. SQL Server Developer призначений для розробки й тестування. Ознайомтеся з [умовами Microsoft](https://learn.microsoft.com/en-us/sql/linux/quickstart-install-connect-docker) перед прийняттям EULA.

## Запуск із кореня проєкту

### Локальний запуск застосунку з MSSQL для ЛЛП

Модуль ЛЛП підключений лише до SQL Server: PostgreSQL-конфігурації `app.datasource.med` у проєкті більше немає. Застосунок читає лише `APP_MIS_DB_URL`, `APP_MIS_DB_USERNAME`, `APP_MIS_DB_PASSWORD`; приймає SQL Server URL із `databaseName`, `encrypt=true` і необовʼязковим `trustServerCertificate=true|false`, без вбудованих облікових даних, дублікатів і невідомих властивостей, і вимагає схему ЛЛП версії 4. Локально ці змінні вказують на Docker `LLPLab`; у production — на `DoctorEleks` (збережені змінні середовища, у репозиторії їх немає). Для звичайного запуску профіль не потрібен. Лабораторний профіль `llp-mssql-lab` зберігає власні жорсткі перевірки (`LLPLab`, `llp_test`, `synthetic-v1`, MIS-стаб) і не послаблюється. `data-med.sql` не виконується: локальна БД ЛЛП починається порожньою, листки створюються через застосунок; перенесення історії не виконується.

```powershell
mvn -B -ntp -pl app -am package -DskipTests '-Dmaven.jar.forceCreation=true'
pwsh -NoProfile -File docker/mssql/start-local.ps1
```

Скрипт бере три змінні з `docker/mssql/.env` у середовище дочірнього процесу, не друкуючи значень, і запускає застосунок без спеціального профілю. Для IntelliJ задайте ті самі три `APP_MIS_DB_*` в оточенні запуску (профіль не потрібен). Не запускайте локальний застосунок одночасно з лабораторними тестами, які використовують `LLPLab`. Після запуску в логах має бути пул `llp`, діалект `SQLServerDialect` і рядок `LLP medication datasource: SQL Server (profiles: default)`. Інші модулі залишаються на PostgreSQL.

### Наскрізна перевірка ЛЛП

На підготовленому порожньому `LLPLab` виконайте `pwsh -NoProfile -File docker/mssql/test.ps1 -E2E`.
Потрібні залежності `frontend` і `tests`, Chromium для Playwright та вільні порти 9099, 18085 і 15173 на loopback.
Скрипт перепаковує моноліт, запускає локальний MIS-стаб, Spring Boot (`llp-mssql-lab`) і Vite.
Для PostgreSQL-підключення med навмисно вказана відсутня БД `disabled_med`.
Тимчасові облікові записи створюються в `lab_core` з випадковими паролями; LDAP вимкнено.
Playwright звіряє успішні HTTP-операції з `docs/Access-Matrix.md`, у Chromium проходить планування
та виконання з другою медсестрою. Після зупинки застосунку скрипт перевіряє записи безпосередньо
в SQL Server та прибирає синтетичні дані ЛЛП. Запускайте окремо від решти лабораторних тестів.

На стенді з одноразовими синтетичними даними: `pwsh -NoProfile -File docker/mssql/rehearse.ps1`. Скрипт звіряє схему, послідовно запускає runtime, PDF, переносник, масштабну звірку й конкурентні сценарії в окремих процесах. Друкує кількість рядків по таблицях і розбіжності. Тести перенесення очищають синтетичні таблиці `llp_fixture` і `LLPLab`; запускати лише на виділеному стенді без паралельних тестів. Для первинної підготовки виконайте команди нижче до `source` включно.

```powershell
docker --context desktop-linux version
docker --context desktop-linux ps -a
node docker/mssql/lab.cjs setup
# Тільки після прийняття ліцензії
$env:ACCEPT_EULA = 'Y'
node docker/mssql/lab.cjs up
node docker/mssql/lab.cjs init
node docker/mssql/lab.cjs verify
node docker/mssql/lab.cjs source
pwsh -NoProfile -File docker/mssql/test.ps1
pwsh -NoProfile -File docker/mssql/test.ps1 -Full
pwsh -NoProfile -File docker/mssql/test.ps1 -Pdf
pwsh -NoProfile -File docker/mssql/test.ps1 -Reactor
pwsh -NoProfile -File docker/mssql/test.ps1 -Transfer
pwsh -NoProfile -File docker/mssql/test.ps1 -Semantics
pwsh -NoProfile -File docker/mssql/test.ps1 -Methods
pwsh -NoProfile -File docker/mssql/test.ps1 -Scale
```

- `setup` створює приватний для стенда файл `.env` з випадковими паролями. Повторне створення заблоковано. Зберігайте його, доки існує том. Не публікуйте файл, вивід `docker inspect` чи розгорнутий Compose config.
- `up` чекає SQL Server 2022, `init` створює LLPLab з маркером і застосовує V001–V004 під bootstrap-користувачем контейнера. Скрипт перевіряє SHA-256 чотирьох пакетів за маніфестом, відмовляється від сторонньої БД. `verify` перевіряє версії, кількість таблиць, FK, CHECK, індексів, наявність фільтрованої унікальності й форму службової схеми `llp_transfer`. Це не повний детектор змін схеми.
- `source` запускає PostgreSQL 16 на tmpfs. Зупинка контейнера знищує його тестове джерело. `LabTransferTest` і `LabAuditHashTest` самостійно готують `llp_fixture` через історичний med master. У `medication-sheet` драйвер PostgreSQL має scope `test`.
- Архівні `db/changelog/med/*`, `db.changelog-master-med.yaml` і `data-med.sql` залишаються в JAR `common`. Застосунок не запускає ці міграції та seed для ЛЛП. Драйвер PostgreSQL у JAR моноліту потрібен іншим модулям.
- `test.ps1` запускайте окремим процесом як у прикладі. Він вилучає успадковані параметри APP, SPRING і LLP у цьому процесі. Локальний HTTP-клієнт обмежено stub на 127.0.0.1:9099. У цільових тестах зовнішні залежності замінені тестовими об’єктами. Для повного моноліту інші модулі як і раніше потребують власних БД. `-Transfer` додатково задає локальні `LLP_SOURCE_*` і `LLP_CORE_*` та виконує тести окремого переносника.
- Застосунок одержує JDBC лише через `APP_MIS_DB_URL`, `APP_MIS_DB_USERNAME`, `APP_MIS_DB_PASSWORD`. Дозволено точну адресу з шаблона й користувача llp_test. Локальна довіра до сертифіката стосується лише контейнера. MSSQL_SA_PASSWORD і LLP_FIXTURE_PASSWORD призначені окремо для bootstrap і тимчасового джерела.
- Тести очікують порожні таблиці, зупинені writer і relay. Java створює синтетичний набір на джерелі, виконує копіювання, rollback до savepoint, повтор і перевірку підміни. Обидві транзакції даних відкочуються. Зберігаються лише схеми, службовий журнал і користувач стенда. `-Full` додає стандартний verify common і medication-sheet.

`-Pdf` окремо запускає Spring Boot smoke-тест реального PDF і перевірки імпорту каталогу, пошуку та виконання призначень з профілем SQL Server. `-Reactor` виконує Maven verify всього backend. `-Transfer` виконує opt-in тести окремого переносника та незалежної звірки. `-Semantics` виконує SQL Server-тести конкурентного створення листка, сітки показників, днів/планування та handover. `-Scale` проганяє синтетику A-профілю (десятки тисяч рядків) через переносник і звірку. Для стандартних тестів `source` також створює окремі БД lab_core, lab_icu і lab_prosth на тому ж tmpfs. JWT-ключ генерується на час тестового процесу.

## Перенесення та звірка

`tools/llp-transfer` — окремий CLI, не частина Spring-застосунку. Він читає `llp_fixture` і лише ключ `drug_interactions.last_import_at` з `lab_core`, пише в `LLPLab` явні колонки пакетами та фіксує курсор у тій самій транзакції, що й дані. Повтор не перезаписує рядки; незалежна звірка перевіряє PK, усі поля, вісім FK, JSON/hash, стани outbox і час імпорту каталогу. Деталі — [tools/llp-transfer/README.md](../../tools/llp-transfer/README.md); корпоративний контракт і підписи — [docs/LLP-DBA.md](../../docs/LLP-DBA.md).

```powershell
mvn -B -ntp -f tools/llp-transfer/pom.xml package -DskipTests
# Змінні беруться з .env у поточному процесі test.ps1; вручну задавайте лише імена.
java '-Duser.timezone=Europe/Kyiv' -jar tools/llp-transfer/target/llp-transfer-1.0.0.jar status
java '-Duser.timezone=Europe/Kyiv' -jar tools/llp-transfer/target/llp-transfer-1.0.0.jar transfer
java '-Duser.timezone=Europe/Kyiv' -jar tools/llp-transfer/target/llp-transfer-1.0.0.jar verify
```

Переносник навмисно обмежений LLPLab і loopback-джерелами. Перед запуском ціль має бути порожньою (без запуску), relay і автори записів — зупинені. Розбіжність звірки переводить запуск у `FAILED` і зберігає захищений файл доказів; дані, значення й хеші у stdout не виводяться. Повторний запуск після `FAILED` потребує очищення цілі й нового запуску, а не продовження старого.

## Зупинка й відновлення

```powershell
docker --context desktop-linux compose -f docker/mssql/compose.yaml -p llp-lab --profile transfer ps
docker --context desktop-linux compose -f docker/mssql/compose.yaml -p llp-lab logs --tail 40 mssql
docker --context desktop-linux compose -f docker/mssql/compose.yaml -p llp-lab --profile transfer down
```

`down` зберігає том SQL Server. Для відновлення повторіть кроки від `up` із тим самим .env. Стенд відтворюється зі скриптів і не потребує резервування тестових рядків. Лише за явного рішення скинути власний тестовий том можна додати `--volumes` до останньої команди. Перевірте ім’я проєкту та вміст тому перед цим. Не застосовуйте глобальний prune.

## Межі

Див. [умови наступного етапу](../../db/mssql/llp/README.md). Переносник підтримує повторний запуск із контрольної точки та незалежну звірку на синтетиці, але залишається лабораторним: він не має погодженого корпоративного контракту DBA, не перевірявся на UI, 32 HTTP-операціях, навантаженні чи реальному відновленні й не призначений для виконання з робочими даними.
