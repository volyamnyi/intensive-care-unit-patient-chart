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
