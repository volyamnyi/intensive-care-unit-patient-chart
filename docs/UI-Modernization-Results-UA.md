# Модернізація UI Supercare

## Повторна модернізація за стилем Superhumans · 18.12.2026

За референсом [Superhumans](https://superhumans.com/) оновлено 57 файлів у `frontend/src`, включно зі шрифтами й ліцензією. Збережено щільність клінічних таблиць, семантику кольорів та обробники дій. Зміни не охоплюють бізнес-логіку, API, авторизацію, маршрути, бази даних чи розгортання. Перелік стосується лише внеску цього етапу. У робочій копії є окремі незакомічені зміни.

### [#586 · Спільні стилі](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/586)

Додано Manrope для заголовків (локальні файли Fontsource 5.3.2 з SIL OFL 1.1), збережено Rubik для тексту. Для основних дій використано фірмовий помаранчевий #FC5E30 з темним текстом. Оновлено фокус, поля дати та часу, прапорці, перемикачі, сповіщення, діалоги й прокручування таблиць. Для довгих списків заголовки залишаються видимими під час прокручування. Для тексту попереджень, помилок, успішних та інформаційних станів виділено контрастні відтінки в обох темах. Заливки статусів і кольори графіків збережено. Перевірено перенесення текстів, локальне прокручування та контраст позначки відкритої доби.

<details>
<summary>Файли у frontend/src</summary>

- `index.css`
- `workspace.css`
- `styles/brand.css`
- `styles/manrope/index.css`
- `styles/manrope/LICENSE`
- `styles/manrope/files/manrope-latin-wght-normal.woff2`
- `styles/manrope/files/manrope-cyrillic-wght-normal.woff2`
- `components/ui/alert.tsx`
- `components/ui/button.tsx`
- `components/ui/checkbox.tsx`
- `components/ui/datetime-input.tsx`
- `components/ui/dialog.tsx`
- `components/ui/select.tsx`
- `components/ui/sonner.tsx`
- `components/ui/switch.tsx`
- `components/ui/table.tsx`

</details>

### [#587 · Вхід і навігація](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/587)

Сторінка входу отримала асиметричну сіро-зелену панель, заголовки з різними накресленнями, піктограми та округлу кнопку. Модулі оформлено як компактні рядки з круглими стрілками. Уніфіковано розташування логотипа, активний пункт та іконки навігації. Додано доступну назву кнопки показу та приховування пароля. Усунуто зміщення кнопки під час натискання, через яке клік потрапляв у поле пароля. Перевірено обов’язковість полів і показ та приховування пароля без надсилання облікових даних.

<details>
<summary>Файли у frontend/src</summary>

- `pages/LoginPage.tsx`
- `pages/AppSelectorPage.tsx`
- `layouts/GlobalLayout.tsx`
- `components/navigation/AppSidebar.tsx`

</details>

### [#588 · ВАІТ і ЛЛП](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/588)

Усунено зміщення панелі листків після прокручування. Причиною був transform після завершення анімації контейнера. Поля пошуку й дії уніфіковано, довгі імена та діагнози переносяться. Колонки епізодів доступні через локальне прокручування на телефоні. Оновлено панелі лікаря й медсестри, часову шкалу, погодинну карту, відображення життєвих показників і форми призначень. У погодинній карті задано ширину стовпця показників, щоб заголовок не закривав перші години. На вузьких екранах статус збереження та кнопки переносяться на окремі рядки. Перевірено сортування та пошук пацієнтів, панель листків після прокручування, ППР і повноекранну погодинну карту.

<details>
<summary>Файли у frontend/src</summary>

- `index.css`
- `workspace.css`
- `components/ui/Sidebar.tsx`
- `pages/doctor/DashboardPage.tsx`
- `pages/doctor/PatientDayPage.tsx`
- `pages/nurse/NurseDashboardPage.tsx`
- `components/icu/ClinicalDayTimeline.tsx`
- `components/icu/DocumentHeader.tsx`
- `components/icu/EpisodeTable.tsx`
- `components/icu/MedicalNotesPanel.tsx`
- `components/icu/PatientStatePanel.tsx`
- `components/icu/ScaleResultsPanel.tsx`
- `components/icu/VitalSignsForm.tsx`
- `components/monitoring/DoctorDashboard.tsx`
- `components/monitoring/HourlyGrid.tsx`
- `components/monitoring/HourlyGridDialog.tsx`
- `components/monitoring/IntensiveCareCard.tsx`
- `components/monitoring/NurseDashboard.tsx`
- `pages/prescription/PrescriptionPage.tsx`
- `pages/prescription/NursePrescriptionPage.tsx`
- `pages/prescription/PrescriptionDetailPage.tsx`
- `components/prescription/PatientPoolSection.tsx`
- `components/prescription/PrescriptionTable.tsx`
- `components/prescription/MedicineSearchInput.tsx`
- `components/prescription/AdministrationRouteSelect.tsx`
- `components/prescription/PrescriptionItemForm.tsx`
- `components/prescription/PrescriptionSpreadsheet.tsx`
- `components/prescription/VitalSignGrid.tsx`

</details>

### [#589 · Передача зміни](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/589)

Прибрано подвійні бокові відступи сторінки. На вузькому екрані селектор відділення й календар мають більше місця. Оновлено піктограму календаря, заголовки, кнопки й оформлення повідомлень. Перевірено сторінку передачі та її окремий набір тестів Playwright.

<details>
<summary>Файли у frontend/src</summary>

- `pages/shiftHandover/ShiftHandoverPage.tsx`
- `components/navigation/AppSidebar.tsx`
- `components/ui/button.tsx`
- `components/ui/alert.tsx`
- `styles/brand.css`

</details>

### [#590 · Протезування](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/590)

Зменшено подвійні відступи, оновлено картки показників, панель процесу й фільтри виробництва. Довгі назви та імена у таблицях переносяться. Закріплення колонки протезиста вимикається на вузьких екранах, щоб решту колонок можна було прочитати. Покращено контраст бланка замірів. Для списків використано 24 синтетичні записи, зокрема довгі імена.

<details>
<summary>Файли у frontend/src</summary>

- `pages/prosthetics/DashboardPage.tsx`
- `pages/prosthetics/ProductionPage.tsx`
- `pages/prosthetics/process/ProcessLayout.tsx`
- `pages/prosthetics/process/LowerLimbMeasurementForm.tsx`
- `components/prosthetics/PatientTable.tsx`
- `components/prosthetics/ProductionWorkItemDrawer.tsx`
- `styles/brand.css`
- `workspace.css`

</details>

### [#591 · Адміністрування й обладнання](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/591)

Обмежено ширину закріпленої колонки матриці доступів на телефонах. Назви операцій переносяться, прапорці помітні та вирівняні. Додано локальне прокручування полів аудиту. Оновлено екранні стилі кнопок і логотипа обладнання для обох тем. Окремо перевірено ширину закріпленої колонки матриці доступів при 320 px.

<details>
<summary>Файли у frontend/src</summary>

- `pages/admin/AdminPage.tsx`
- `components/common/AuditEventConsole.tsx`
- `components/common/AuditLogTable.tsx`
- `components/ui/checkbox.tsx`
- `pages/equipment-checks.css`
- `styles/brand.css`
- `workspace.css`

</details>

### Перевірка

Збірка TypeScript і Vite пройшла. Oxlint завершився без помилок із 21 попередженням. Playwright handover-ui пройшов 10/10 сценаріїв. У Chromium перевірено 17 маршрутів на 8 розмірах екрана у двох темах, разом 272 комбінації. Горизонтального переповнення документа та необроблених помилок JavaScript не виявлено. Використано локальну збірку й синтетичні відповіді API.

Фінальний повний прогін Vitest пройшов 1464/1464 тестів у 162 файлах. Під час проміжного запуску одночасно зі збіркою й Chromium два сценарії завершилися з помилками й зафіксовано тайм-аут Vitest. Обидва пройшли в окремій перевірці 126/126 та в повному повторному запуску без зміни наявних тестів.

- Розміри вікна у пікселях — 1920×1080, 1440×900, 1366×800, 1024×768, 768×1024, 390×844, 360×800 та 320×800. Додаткові перевірки панелей і діалогів виконано на 320×800. Для великих таблиць передбачено внутрішнє прокручування.
- [Локальна галерея 76 знімків](../tests/test-results/ui-layout/index.html) доступна в цій робочій копії до очищення тестових результатів. Для повторного отримання PNG потрібні встановлені залежності та Chromium для Playwright. Виконати з кореня в PowerShell.

```powershell
npm --prefix frontend run build
$env:UI_SCREENSHOTS='1'
node tests/scripts/ui-layout-smoke.cjs
```

### Відомі проблеми та межі перевірки

- У ВАІТ на панелях лікаря та медсестри помилка запиту епізодів перетворюється на порожній список і повідомлення «Немає активних пацієнтів». Обробку помилок не змінювали. Збереження даних і виконання призначень на сервері не перевіряли.
- Для сторінки передачі зміни GlobalLayout показує загальний підзаголовок «Вибір додатку». Вибір підпису залежить від логіки маршруту, яку залишено без змін. Наскрізного тесту із сервером не було.
- Використано тестовий профіль без реальної авторизації. Картки модулів зберігають наявну поведінку при натисканні.
- У браузері перевірено списки та виробничу панель. Не всі вкладені кроки майстра та варіанти форм замірів перевірено вручну.
- Перевірка охопила екранний вигляд із тестовими відповідями. Запис прав, дані реального аудиту та фізичний друк не перевіряли.
- Vite попереджає про пакети понад 500 кБ після мінімізації. Поділ коду не змінювали.

---

## Перший етап · історичні результати

Локальні зміни від 18.12.2026 охоплюють 36 файлів інтерфейсу. Змінено CSS та класи компонентів. Попередні незакомічені зміни проєкту не входять до цього звіту.

## Опубліковані GitHub Issues

- [#586 UI • Спільні компоненти й теми](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/586)
- [#587 UI • Вхід, вибір модуля та навігація](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/587)
- [#588 UI • ВАІТ та лікарські призначення](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/588)
- [#589 UI • Передача зміни](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/589)
- [#590 UI • Виробництво протезів](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/590)
- [#591 UI • Адміністрування й обладнання](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/591)

## Загальна перевірка

- Vitest у повторному повному запуску пройшов 1463 із 1464 тестів. Єдиний збій у bloodComponentCss.test.ts спричинив порядок оголошення теми. Тест шукає першу згадку `.dark` у файлі. Директиву Tailwind перенесено після блоків змінних. Повторно пройдено 44/44 тести у семи файлах, включно з цим тестом. Тести не редагувалися.
- Playwright handover-ui пройшов 10 із 10 сценаріїв. Chromium перевірено на ширинах 320, 375, 768, 1280 і 1440 px. На 15 базових маршрутах не зафіксовано горизонтального переповнення документа. Використано синтетичний профіль і перехоплення API, включно з відповідями про недоступність даних. Ця перевірка не покриває всі вкладені стани та заповнені форми.
- Vite попереджає про розмір окремих пакетів понад 500 кБ. Поділ коду не змінювали. Сервер, бази даних, CI та розгортання не залучали.

## 1. UI • Спільні компоненти й теми

Додано токени контрастних кнопок і меж полів, заголовків таблиць, вибраних рядків, висоти контролів і тіней. Варіанти dark прив’язано до класу застосунку. Виправлено некоректні змінні вторинної кнопки. Для діалогів і спливних панелей обмежено висоту, для довгих підписів додано перенесення. Оновлено стани помилок, попереджень, вкладок, смуг прокручування та виділення рядків. Збережено непрозорий фокус.

### Змінені файли

- `frontend/src/index.css`
- `frontend/src/workspace.css`
- `frontend/src/components/ui/alert.tsx`
- `frontend/src/components/ui/badge.tsx`
- `frontend/src/components/ui/button.tsx`
- `frontend/src/components/ui/card.tsx`
- `frontend/src/components/ui/dialog.tsx`
- `frontend/src/components/ui/dropdown-menu.tsx`
- `frontend/src/components/ui/input.tsx`
- `frontend/src/components/ui/label.tsx`
- `frontend/src/components/ui/popover.tsx`
- `frontend/src/components/ui/select.tsx`
- `frontend/src/components/ui/table.tsx`
- `frontend/src/components/ui/tabs.tsx`
- `frontend/src/components/ui/textarea.tsx`
- `frontend/src/components/ui/tooltip.tsx`

### Перевірка та обмеження

Збірка фронтенду пройшла. Oxlint завершився без помилок, з 21 попередженням по проєкту. Перевірки адаптивності, фокуса та CSS клінічного маркування пройшли після виправлень, 44/44. Перевірено обидві теми у Chromium. Інші браузери не перевірялися.

## 2. UI • Вхід, вибір модуля та навігація

Оновлено двоколонковий вхід і картки модулів. У шапці на вузькому екрані звільнено місце для назви та підпису. Виділено активні пункти, вирівняно іконки й верхню межу навігації, додано прокручування меню та перенесення імені.

### Змінені файли

- `frontend/src/layouts/GlobalLayout.tsx`
- `frontend/src/components/navigation/AppSidebar.tsx`
- `frontend/src/components/navigation/Breadcrumbs.tsx`
- `frontend/src/pages/LoginPage.tsx`
- `frontend/src/pages/AppSelectorPage.tsx`

### Перевірка та обмеження

Збірка фронтенду пройшла. Oxlint завершився без помилок, з 21 попередженням по проєкту. У Chromium перевірено вхід і вибір модуля на п’яти ширинах. Реальну авторизацію не перевіряли.

## 3. UI • ВАІТ та лікарські призначення

Виправлено вихід полів за двоколонкову сітку створення карти. У таблиці епізодів діагноз переноситься. Оновлено порожні стани, бічну панель пацієнта, зведення відділення, фільтри пацієнтів, шапки лікаря й медсестри, панель медсестри та оформлення звіту про антибіотики.

### Змінені файли

- `frontend/src/components/ui/Sidebar.tsx`
- `frontend/src/components/icu/EpisodeTable.tsx`
- `frontend/src/pages/doctor/CreateCardPage.tsx`
- `frontend/src/pages/doctor/DepartmentDashboardPage.tsx`
- `frontend/src/components/prescription/PatientPoolSection.tsx`
- `frontend/src/pages/prescription/PrescriptionPage.tsx`
- `frontend/src/pages/prescription/NursePrescriptionPage.tsx`
- `frontend/src/pages/prescription/antibiotics/AntibioticPage.tsx`

### Перевірка та обмеження

Збірка фронтенду пройшла. Oxlint завершився без помилок, з 21 попередженням по проєкту. Перевірено списки, створення карти, звіт і зведення на п’яти ширинах з імітацією API. Наповнені погодинні сітки та роботу з реальними призначеннями наскрізно не перевіряли.

## 4. UI • Передача зміни

Оновлено поле відділення, заголовок сторінки та календар. Відокремлено заголовки колонок, зроблено кнопки підтвердження виразнішими, збережено прокручування календаря і закріплений стовпець.

### Змінені файли

- `frontend/src/pages/shiftHandover/ShiftHandoverPage.tsx`
- `frontend/src/components/handover/HandoverCalendar.tsx`

### Перевірка та обмеження

Збірка фронтенду пройшла. Oxlint завершився без помилок, з 21 попередженням по проєкту. Playwright handover-ui 10/10 з синтетичними даними. У шапці залишається загальний підпис «Вибір додатку» з наявної логіки вибору заголовка.

## 5. UI • Виробництво протезів

Захищено іконки від стиснення, адаптовано колонки показників до вузьких екранів. Навігація процесу отримала фон поверхні, контент використовує динамічну висоту вікна та може стискатися в межах панелі.

### Змінені файли

- `frontend/src/pages/prosthetics/DashboardPage.tsx`
- `frontend/src/pages/prosthetics/ProductionPage.tsx`
- `frontend/src/pages/prosthetics/process/ProcessLayout.tsx`

### Перевірка та обмеження

Збірка фронтенду пройшла. Oxlint завершився без помилок, з 21 попередженням по проєкту. Перевірено огляд, моніторинг і вибір пацієнта на п’яти ширинах. Без контексту замовлення вибір і перегляд замовлення повертали до вибору пацієнта. У процесі перевірено лише стани недоступних даних.

## 6. UI • Адміністрування й обладнання

Уніфіковано відступи, заголовки і картки адмінпанелі. Для обладнання оновлено екранні стилі форм і навігації, додано перенесення назв і локальне прокручування журналу. Стилі друку обладнання залишено без змін.

### Змінені файли

- `frontend/src/pages/admin/AdminPage.tsx`
- `frontend/src/pages/equipment-checks.css`

### Перевірка та обмеження

Збірка фронтенду пройшла. Oxlint завершився без помилок, з 21 попередженням по проєкту. Перевірено стартові екрани на п’яти ширинах з імітацією API. Повний цикл із наповненою матрицею прав і друк фізичних бланків не перевіряли.
