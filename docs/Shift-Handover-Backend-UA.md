# Передача чергування — початок backend #479

27.11.2026. **Часткова реалізація, не готова функціональність підтвердження.**

## Реалізовано

- Maven-модуль `backend/shift-handover`, включений у reactor та залежності app.
  Наразі чистий Java domain без Spring beans, API або залежностей інших features.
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
Немає БД, міграцій, persistence, HTTP, справжніх підписів, audit-outbox,
idempotency store, source recheck чи робочого UI.
Чинні ICU/MED/PROSTH datasources і production не змінені.

## Перевірки

- `mvn -pl shift-handover -am verify`: **9 tests, 0 failures/errors**,
  JaCoCo floor виконано.
- `mvn -pl shift-handover -am checkstyle:check -q`: успішно.
- `mvn -pl app -am compile -q`: весь app reactor компілюється.
- Без CI/push/deploy; frontend не змінювався.

## Наступний етап

Окремий opt-in datasource/changelog для handover, persistent grants/membership/
assignments, aggregate/revision/confirmation, idempotency та обов'язковий audit
в одній локальній транзакції. До відкриття confirmation API потрібні негативні
інтеграційні тести rollback при audit failure, grant revocation/version race,
власний review для адміністративного прийняття та source freshness policy.
Жодних автоматичних production grants або вгадування mapping відділень.
