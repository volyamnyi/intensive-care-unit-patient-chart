# Передача чергування — перший інтерактивний UX-фрагмент

Issue #478; 26.11.2026. **Статус: часткова реалізація, не прийнята фаза.**

## Де розташований

- `frontend/src/components/handover/HandoverPrototype.tsx` — ізольований React-компонент.
- `frontend/src/components/handover/prototypeModel.ts` — синтетична state machine.
- Поруч — reducer та React Testing Library тести.

Компонент не імпортується в `App.tsx`, не має робочого маршруту й не викликає API.
Це не демонстрація двох автентифікованих сесій: перемикач лише змінює UX-перспективу.
Окремий dev-entry — `frontend/handover-prototype.html` і
`frontend/src/dev/handoverPrototype.tsx`, з перевіркою `import.meta.env.DEV`.
Запуск: `npm run dev` у `frontend/`, потім
`http://localhost:5173/handover-prototype.html`.
Цей HTML не є input стандартного production build; не додавати його до rollout.

## Що вже можна перевірити

1. Outgoing: перевірка готовності (демо) → здача revision 1.
2. Incoming: відкрити картку — кількість reviewed не змінюється.
3. Явно переглянути картку ППР; прихована фільтром картка іншої групи
   продовжує блокувати загальне прийняття.
4. Переглянути іншу картку й підтвердити checklist → прийняти ту саму revision.
5. Замість прийняття повернути з непорожньою причиною → revision 2,
   нові reviews; історія revision 1 не видаляється.
6. Outgoing фіксує no-show → head із причиною призначає тимчасового
   приймача → новий явний перегляд, без зміни submitted revision.
7. Reader не має кнопок підтвердження.

8. Редагувати вісім структурованих полів у чернетці; порожнє поле блокує
   готовність із конкретною назвою. Редагування READY повертає DRAFT.
9. У симуляторі джерел увімкнути недоступність: статистика показує unavailable,
   а не нуль; до ready потрібна причина/походження ручного резерву (демо).
10. Після submit симулювати істотну подію → accept заблокований; outgoing може
    відкликати з причиною, опрацювати нову редакцію й повторно здати.
11. Архів показує зафіксований при submit зміст усіх карток без UI-фільтра.
    Редагування наступної revision не змінює попередній знімок.
12. Пам'ятка — побайтова копія PNG S2 в
    `frontend/public/handover/algorithm.png`, checksum звірений з оригіналом.
    Dialog має mobile fullscreen, zoom 100–300%, прокручування, Escape/focus return.
    Затвердженої текстової альтернативи ще немає.

Жоден текст не є призначенням чи клінічними рекомендаціями. Історія в пам'яті —
не аудит; після розмонтування дані губляться. Перевірка восьми полів не є
клінічною валідацією всіх секцій S2. Client-side guards не є authorization controls.

## Що ще потрібно для завершення #478

- Повний UX із §9: інтегровані статистика/нарада, редактори спеціальних секцій,
  стани error/conflict, порожня передача; нинішні S2-секції — макет складу полів.
- Погоджені department/shift labels, інтервали та параметри D-реєстру.
- Серверний архів з фільтрами/пагінацією, report/print preview та amendments.
- Візуальне приймання проти S3; базове адаптивне розташування не є pixel-perfect макетом.
- Два незалежні користувачі й серверна авторизація — перевірка на реальному
  backend у наступних фазах, не перемикач ролей цього прототипу.
- Клінічне/UX-погодження власником; issue не закривати за самими unit-тестами.

## Перевірки

`npx vitest run src/components/handover` — 2 файли, **16 тестів пройдено**.
`npm run build` — успішно; `npm run lint` — 0 errors (попередження поза новими файлами).
Повний Vitest після розширення: **118 файлів / 1125 тестів пройдено**, 79.31 с.
У stderr є попередження React act/Base UI та jsdom print поза новими тестами;
успішний результат не є доказом браузерної чи клінічної доступності.

Окремий opt-in Playwright:
`npx playwright test --config=handover-prototype.config.ts` у `tests/` —
**9/9 passed**, 360/768/1280 px, без auth setup/MIS/LDAP/backend.
Тести лежать у `tests/prototypes/`, не підключені до стандартних клінічних projects.
Покриття: explicit review/global blocker, frozen archive обох груп,
unavailable/fallback/field completeness, memo checksum/load/zoom/Escape/focus,
відсутність document horizontal overflow у перевірених станах та API-викликів.

Живий in-app браузер також перевірив завантаження PNG (naturalWidth=1024),
відсутність document overflow у відкритій пам'ятці та 0 console errors.
Клінічне приймання і незалежні автентифіковані сесії не проводилися.
