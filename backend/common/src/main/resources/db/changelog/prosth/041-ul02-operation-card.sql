--liquibase formatted sql

--changeset split-prosth:41
--comment TP-UL-02 aligned with the approved operation card: stage/step names from the PDF, per-step PPE screens (items only, no checkboxes), verbatim checkbox texts, product specification / operation card links and extra checks. PPE items are plain snapshot elements flagged by the «ЗІЗ:» message, so the wizard renders them on the standalone screen before the step.

-- 1. Stage names (PDF wording)
UPDATE prosthetics_template_stages SET name = 'Вакуумне термоформування тестової гільзи + примірка', updated_at = NOW()
WHERE id = 'd0000042-0000-0000-0000-000000000042';
UPDATE prosthetics_template_stages SET name = 'Виготовлення прототипу протеза', updated_at = NOW()
WHERE id = 'd0000043-0000-0000-0000-000000000043';
UPDATE prosthetics_template_stages SET name = 'Виготовлення внутрішньої постійної гільзи', updated_at = NOW()
WHERE id = 'd0000044-0000-0000-0000-000000000044';
UPDATE prosthetics_template_stages SET name = 'Виготовлення зовнішньої постійної гільзи (дорощення + ламінація + обробка)', updated_at = NOW()
WHERE id = 'd0000045-0000-0000-0000-000000000045';
UPDATE prosthetics_template_stages SET name = 'Підготовка до примірки + примірка та визначення довжини протеза', updated_at = NOW()
WHERE id = 'd0000046-0000-0000-0000-000000000046';
UPDATE prosthetics_template_stages SET name = 'Остаточне складання протеза + фінальна примірка та налаштування протеза', updated_at = NOW()
WHERE id = 'd0000047-0000-0000-0000-000000000047';
UPDATE prosthetics_template_stages SET name = 'Видача протеза', updated_at = NOW()
WHERE id = 'd0000048-0000-0000-0000-000000000048';
UPDATE prosthetics_template_stages SET name = 'Фіксація протеза', updated_at = NOW()
WHERE id = 'd0000049-0000-0000-0000-000000000049';

-- 2. Split steps where a stage has two PPE groups: термоформування → обробка
INSERT INTO prosthetics_template_steps
    (id, stage_id, order_index, name, description, step_type, mandatory, allow_backward, auto_start_timer, norm_duration_min)
VALUES
    ('e0000121-0000-0000-0000-000000000121', 'd0000042-0000-0000-0000-000000000042', 2, 'Обробка тестової гільзи', 'Підтвердіть отвори для електродів та обробку країв тестової гільзи.', 'CHECKLIST', true, true, false, NULL),
    ('e0000122-0000-0000-0000-000000000122', 'd0000044-0000-0000-0000-000000000044', 2, 'Обробка постійної внутрішньої гільзи', 'Підтвердіть отвори для електродів та обробку країв постійної внутрішньої гільзи.', 'CHECKLIST', true, true, false, NULL),
    ('e0000123-0000-0000-0000-000000000123', 'd0000045-0000-0000-0000-000000000045', 2, 'Обробка зовнішньої несучої гільзи', 'Підтвердіть обробку країв зовнішньої несучої гільзи.', 'CHECKLIST', true, true, false, NULL);

-- 3. Step renames / order and descriptions
UPDATE prosthetics_template_steps SET name = 'Термоформування тестової гільзи', order_index = 1,
       description = 'Підтвердіть формування тестової гільзи.', updated_at = NOW()
WHERE id = 'e0000105-0000-0000-0000-000000000105';
UPDATE prosthetics_template_steps SET order_index = 3, updated_at = NOW()
WHERE id = 'e0000106-0000-0000-0000-000000000106';
UPDATE prosthetics_template_steps SET description = 'Заповніть комплектацію протеза та підтвердіть її відповідність специфікації виробу.', updated_at = NOW()
WHERE id = 'e0000107-0000-0000-0000-000000000107';
UPDATE prosthetics_template_steps SET description = 'Підтвердіть складання прототипу відповідно до операційної карти.', updated_at = NOW()
WHERE id = 'e0000108-0000-0000-0000-000000000108';
UPDATE prosthetics_template_steps SET name = 'Термоформування постійної внутрішньої гільзи', order_index = 1,
       description = 'Підтвердіть формування постійної внутрішньої гільзи.', updated_at = NOW()
WHERE id = 'e0000110-0000-0000-0000-000000000110';
UPDATE prosthetics_template_steps SET order_index = 3, updated_at = NOW()
WHERE id = 'e0000111-0000-0000-0000-000000000111';
UPDATE prosthetics_template_steps SET name = 'Ламінація зовнішньої несучої гільзи', order_index = 2,
       description = 'Підтвердіть ламінацію зовнішньої несучої гільзи.', updated_at = NOW()
WHERE id = 'e0000113-0000-0000-0000-000000000113';
UPDATE prosthetics_template_steps SET name = 'Підготовка до примірки',
       description = 'Підтвердіть складання протеза відповідно до операційної карти.', updated_at = NOW()
WHERE id = 'e0000114-0000-0000-0000-000000000114';
UPDATE prosthetics_template_steps SET name = 'Примірка та визначення довжини протеза (з пацієнтом)',
       description = 'Підтвердіть відповідність довжини зовнішньої гільзи анатомічним параметрам і функціональним вимогам.', updated_at = NOW()
WHERE id = 'e0000115-0000-0000-0000-000000000115';
UPDATE prosthetics_template_steps SET description = 'Підтвердіть відсутність гострих країв і задирок, безшумний плавний рух шарнірів та надійне з’єднання компонентів.', updated_at = NOW()
WHERE id = 'e0000116-0000-0000-0000-000000000116';
UPDATE prosthetics_template_steps SET name = 'Фінальна примірка та налаштування протеза (з пацієнтом)',
       description = 'Підтвердіть налаштування електродів і коректну роботу механізмів під час функціональних рухів.', updated_at = NOW()
WHERE id = 'e0000117-0000-0000-0000-000000000117';

-- 4. Messages that duplicated the standalone ЗІЗ screen or an unresolved link are removed
DELETE FROM prosthetics_template_elements WHERE id = 'f0000404-0000-0000-0000-000000000404';
DELETE FROM prosthetics_template_elements WHERE id = 'f0000414-0000-0000-0000-000000000414';
DELETE FROM prosthetics_template_elements WHERE id = 'f0000425-0000-0000-0000-000000000425';

-- 5. ЗІЗ screen title carriers («ЗІЗ: <Заголовок>») — the wizard hides them from the step card
UPDATE prosthetics_template_elements SET label = 'ЗІЗ: Зняття мірок', updated_at = NOW()
WHERE id = 'f0000400-0000-0000-0000-000000000400';
UPDATE prosthetics_template_elements SET label = 'ЗІЗ: Примірка', updated_at = NOW()
WHERE id = 'f0000408-0000-0000-0000-000000000408';
UPDATE prosthetics_template_elements SET label = 'ЗІЗ: Примірка', updated_at = NOW()
WHERE id = 'f0000419-0000-0000-0000-000000000419';
UPDATE prosthetics_template_elements SET label = 'ЗІЗ: Примірка', updated_at = NOW()
WHERE id = 'f0000431-0000-0000-0000-000000000431';

-- 6. Verbally approved checkbox texts (operations card wording)
UPDATE prosthetics_template_elements SET label = 'Гіпсовий негатив перевірено на відповідність антропометричним даним', updated_at = NOW()
WHERE id = 'f0000402-0000-0000-0000-000000000402';
UPDATE prosthetics_template_elements SET label = 'Гіпсовий позитив перевірено на відповідність бланку замірів', updated_at = NOW()
WHERE id = 'f0000405-0000-0000-0000-000000000405';
UPDATE prosthetics_template_elements SET label = 'Гільза сформована', order_index = 3, updated_at = NOW()
WHERE id = 'f0000406-0000-0000-0000-000000000406';
UPDATE prosthetics_template_elements SET label = 'Краї заокруглені та відполіровані, зроблено отвір для примірки', order_index = 5, updated_at = NOW()
WHERE id = 'f0000407-0000-0000-0000-000000000407';
UPDATE prosthetics_template_elements SET label = 'Тестову гільзу перевірено на відповідність фактичним антропометричним даним пацієнта', order_index = 2, updated_at = NOW()
WHERE id = 'f0000409-0000-0000-0000-000000000409';
UPDATE prosthetics_template_elements SET label = 'Прототип зібрано відповідно до ОК (операційної карти)', updated_at = NOW()
WHERE id = 'f0000415-0000-0000-0000-000000000415';
UPDATE prosthetics_template_elements SET label = 'Проведено тестування протеза на пацієнті: перевірено посадку, функціональність та правильність взаємного розташування всіх елементів', order_index = 2, updated_at = NOW()
WHERE id = 'f0000416-0000-0000-0000-000000000416';
UPDATE prosthetics_template_elements SET label = 'Гільза сформована', order_index = 3, updated_at = NOW()
WHERE id = 'f0000417-0000-0000-0000-000000000417';
UPDATE prosthetics_template_elements SET label = 'Краї заокруглені та відполіровані', order_index = 5, updated_at = NOW()
WHERE id = 'f0000418-0000-0000-0000-000000000418';
UPDATE prosthetics_template_elements SET label = 'Постійну внутрішню гільзу перевірено на відповідність фактичним антропометричним даним пацієнта', order_index = 2, updated_at = NOW()
WHERE id = 'f0000420-0000-0000-0000-000000000420';
UPDATE prosthetics_template_elements SET label = 'Електроди коректно спрацьовують на попередньо обраних протезистом ділянках', order_index = 3, updated_at = NOW()
WHERE id = 'f0000421-0000-0000-0000-000000000421';
UPDATE prosthetics_template_elements SET label = 'Гільза заламінована', order_index = 3, updated_at = NOW()
WHERE id = 'f0000423-0000-0000-0000-000000000423';
UPDATE prosthetics_template_elements SET label = 'Краї заокруглені та відполіровані', order_index = 4, updated_at = NOW()
WHERE id = 'f0000424-0000-0000-0000-000000000424';
UPDATE prosthetics_template_elements SET label = 'Протез зібрано відповідно до ОК (операційної карти)', updated_at = NOW()
WHERE id = 'f0000426-0000-0000-0000-000000000426';
UPDATE prosthetics_template_elements SET label = 'Довжина зовнішньої гільзи відповідає анатомічним параметрам збереженої кінцівки та функціональним вимогам', updated_at = NOW()
WHERE id = 'f0000427-0000-0000-0000-000000000427';
UPDATE prosthetics_template_elements SET label = 'Заклепки на протезі щільно підтягнуті, обтиснуті до повного профілю, не мають гострих країв та задирок', updated_at = NOW()
WHERE id = 'f0000428-0000-0000-0000-000000000428';
UPDATE prosthetics_template_elements SET label = 'Шарнірні з’єднання забезпечують безшумне, легке, плавне переміщення складових частин', updated_at = NOW()
WHERE id = 'f0000429-0000-0000-0000-000000000429';
UPDATE prosthetics_template_elements SET label = 'Всі компоненти надійно з’єднані між собою, протез готовий до фінального налаштування кріплення на пацієнті', updated_at = NOW()
WHERE id = 'f0000430-0000-0000-0000-000000000430';
UPDATE prosthetics_template_elements SET label = 'Посилення електродів встановлено на необхідний рівень; електроди працюють коректно', order_index = 2, updated_at = NOW()
WHERE id = 'f0000432-0000-0000-0000-000000000432';
UPDATE prosthetics_template_elements SET label = 'Всі механізми спрацьовують правильно під час виконання пацієнтом функціональних рухів', order_index = 3, updated_at = NOW()
WHERE id = 'f0000433-0000-0000-0000-000000000433';
UPDATE prosthetics_template_elements SET label = 'У протезі забезпечується ротація кисті відносно гільзи передпліччя', order_index = 2, updated_at = NOW()
WHERE id = 'f0000434-0000-0000-0000-000000000434';
UPDATE prosthetics_template_elements SET label = 'При згинанні в ліктьовому суглобі м’які тканини кукси утримуються в гільзі, не нависають над її верхнім краєм і не затискаються нею', order_index = 3, updated_at = NOW()
WHERE id = 'f0000435-0000-0000-0000-000000000435';
UPDATE prosthetics_template_elements SET label = 'Знає принцип дії протеза із зовнішнім джерелом енергії', updated_at = NOW()
WHERE id = 'f0000436-0000-0000-0000-000000000436';
UPDATE prosthetics_template_elements SET label = 'Знає, як змінити / зняти термінальний девайс', updated_at = NOW()
WHERE id = 'f0000437-0000-0000-0000-000000000437';
UPDATE prosthetics_template_elements SET label = 'Знає, як здійснювати ротацію термінального девайсу у променево-зап’ястковому вузлі', updated_at = NOW()
WHERE id = 'f0000438-0000-0000-0000-000000000438';
UPDATE prosthetics_template_elements SET label = 'Знає, що таке протяжний чохол, та може його застосовувати при вдяганні протеза', updated_at = NOW()
WHERE id = 'f0000439-0000-0000-0000-000000000439';
UPDATE prosthetics_template_elements SET label = 'Протез фінально оглянутий ззовні на предмет пошкоджень чи несправностей', order_index = 2, updated_at = NOW()
WHERE id = 'f0000440-0000-0000-0000-000000000440';
UPDATE prosthetics_template_elements SET label = 'На протез нанесено маркування', order_index = 3, updated_at = NOW()
WHERE id = 'f0000441-0000-0000-0000-000000000441';

-- 7. Elements moved to the split «Обробка …» steps
UPDATE prosthetics_template_elements SET step_id = 'e0000121-0000-0000-0000-000000000121', order_index = 5, updated_at = NOW()
WHERE id = 'f0000407-0000-0000-0000-000000000407';
UPDATE prosthetics_template_elements SET step_id = 'e0000122-0000-0000-0000-000000000122', order_index = 5, updated_at = NOW()
WHERE id = 'f0000418-0000-0000-0000-000000000418';
UPDATE prosthetics_template_elements SET step_id = 'e0000123-0000-0000-0000-000000000123', order_index = 4, updated_at = NOW()
WHERE id = 'f0000424-0000-0000-0000-000000000424';

-- 8. New checks and document links
INSERT INTO prosthetics_template_elements
    (id, step_id, order_index, element_type, label, placeholder, required, unit, min_value, max_value, options, validation_rules)
VALUES
    -- Stage 1
    ('f0000442-0000-0000-0000-000000000442', 'e0000100-0000-0000-0000-000000000100', 1, 'CHECKBOX', 'Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000443-0000-0000-0000-000000000443', 'e0000101-0000-0000-0000-000000000101', 2, 'CHECKBOX', 'Визначено попереднє місце розташування електродів', NULL, true, NULL, NULL, NULL, NULL, NULL),
    -- Stage 2
    ('f0000444-0000-0000-0000-000000000444', 'e0000103-0000-0000-0000-000000000103', 2, 'CHECKBOX', 'На позитив встановлено імітатори електродів', NULL, true, NULL, NULL, NULL, NULL, NULL),
    -- Stage 3.1 Термоформування
    ('f0000445-0000-0000-0000-000000000445', 'e0000105-0000-0000-0000-000000000105', 0, 'STEP_MESSAGE', 'ЗІЗ: Термоформування', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000446-0000-0000-0000-000000000446', 'e0000105-0000-0000-0000-000000000105', 1, 'CHECKBOX', 'Засоби індивідуального захисту: латексні рукавички підвищеної міцності', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000447-0000-0000-0000-000000000447', 'e0000105-0000-0000-0000-000000000105', 2, 'CHECKBOX', 'Засоби індивідуального захисту: м’які тканинні терморукавиці', NULL, false, NULL, NULL, NULL, NULL, NULL),
    -- Stage 3.2 Обробка
    ('f0000449-0000-0000-0000-000000000449', 'e0000121-0000-0000-0000-000000000121', 0, 'STEP_MESSAGE', 'ЗІЗ: Обробка гільзи', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000450-0000-0000-0000-000000000450', 'e0000121-0000-0000-0000-000000000121', 1, 'CHECKBOX', 'Засоби індивідуального захисту: захисні окуляри', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000451-0000-0000-0000-000000000451', 'e0000121-0000-0000-0000-000000000121', 2, 'CHECKBOX', 'Засоби індивідуального захисту: респіратор', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000452-0000-0000-0000-000000000452', 'e0000121-0000-0000-0000-000000000121', 3, 'CHECKBOX', 'Засоби індивідуального захисту: захисні навушники', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000448-0000-0000-0000-000000000448', 'e0000121-0000-0000-0000-000000000121', 4, 'CHECKBOX', 'Зроблені отвори для електродів', NULL, true, NULL, NULL, NULL, NULL, NULL),
    -- Stage 3.3 Примірка
    ('f0000453-0000-0000-0000-000000000453', 'e0000106-0000-0000-0000-000000000106', 1, 'CHECKBOX', 'Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000454-0000-0000-0000-000000000454', 'e0000106-0000-0000-0000-000000000106', 3, 'CHECKBOX', 'Електроди коректно спрацьовують на попередньо обраних протезистом ділянках', NULL, true, NULL, NULL, NULL, NULL, NULL),
    -- Stage 4.1 Комплектація
    ('f0000455-0000-0000-0000-000000000455', 'e0000107-0000-0000-0000-000000000107', 5, 'TEXT_INPUT', 'Інші компоненти', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000456-0000-0000-0000-000000000456', 'e0000107-0000-0000-0000-000000000107', 6, 'CHECKBOX', 'Комплектацію сформовано відповідно до специфікації виробу', NULL, true, NULL, NULL, NULL, NULL, NULL),
    ('f0000457-0000-0000-0000-000000000457', 'e0000107-0000-0000-0000-000000000107', 7, 'DOCUMENT_LINK', 'Відкрити специфікацію виробу', NULL, false, NULL, NULL, NULL, NULL, NULL),
    -- Stage 4.2 Складання прототипу
    ('f0000458-0000-0000-0000-000000000458', 'e0000108-0000-0000-0000-000000000108', 2, 'DOCUMENT_LINK', 'Відкрити операційну карту', NULL, false, NULL, NULL, NULL, NULL, NULL),
    -- Stage 4.3 Примірка прототипу
    ('f0000459-0000-0000-0000-000000000459', 'e0000109-0000-0000-0000-000000000109', 0, 'STEP_MESSAGE', 'ЗІЗ: Примірка', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000460-0000-0000-0000-000000000460', 'e0000109-0000-0000-0000-000000000109', 1, 'CHECKBOX', 'Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички', NULL, false, NULL, NULL, NULL, NULL, NULL),
    -- Stage 5.1 Термоформування
    ('f0000461-0000-0000-0000-000000000461', 'e0000110-0000-0000-0000-000000000110', 0, 'STEP_MESSAGE', 'ЗІЗ: Термоформування', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000462-0000-0000-0000-000000000462', 'e0000110-0000-0000-0000-000000000110', 1, 'CHECKBOX', 'Засоби індивідуального захисту: латексні рукавички підвищеної міцності', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000463-0000-0000-0000-000000000463', 'e0000110-0000-0000-0000-000000000110', 2, 'CHECKBOX', 'Засоби індивідуального захисту: м’які тканинні терморукавиці', NULL, false, NULL, NULL, NULL, NULL, NULL),
    -- Stage 5.2 Обробка
    ('f0000465-0000-0000-0000-000000000465', 'e0000122-0000-0000-0000-000000000122', 0, 'STEP_MESSAGE', 'ЗІЗ: Обробка гільзи', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000466-0000-0000-0000-000000000466', 'e0000122-0000-0000-0000-000000000122', 1, 'CHECKBOX', 'Засоби індивідуального захисту: захисні окуляри', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000467-0000-0000-0000-000000000467', 'e0000122-0000-0000-0000-000000000122', 2, 'CHECKBOX', 'Засоби індивідуального захисту: респіратор', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000468-0000-0000-0000-000000000468', 'e0000122-0000-0000-0000-000000000122', 3, 'CHECKBOX', 'Засоби індивідуального захисту: захисні навушники', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000464-0000-0000-0000-000000000464', 'e0000122-0000-0000-0000-000000000122', 4, 'CHECKBOX', 'Зроблені отвори для електродів', NULL, true, NULL, NULL, NULL, NULL, NULL),
    -- Stage 5.3 Примірка
    ('f0000469-0000-0000-0000-000000000469', 'e0000111-0000-0000-0000-000000000111', 1, 'CHECKBOX', 'Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000470-0000-0000-0000-000000000470', 'e0000111-0000-0000-0000-000000000111', 4, 'CHECKBOX', 'Задано необхідні вісі для виготовлення формоутворюючої моделі', NULL, true, NULL, NULL, NULL, NULL, NULL),
    -- Stage 6.2 Ламінація
    ('f0000471-0000-0000-0000-000000000471', 'e0000113-0000-0000-0000-000000000113', 0, 'STEP_MESSAGE', 'ЗІЗ: Ламінація', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000472-0000-0000-0000-000000000472', 'e0000113-0000-0000-0000-000000000113', 1, 'CHECKBOX', 'Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000473-0000-0000-0000-000000000473', 'e0000113-0000-0000-0000-000000000113', 2, 'CHECKBOX', 'Засоби індивідуального захисту: респіратор', NULL, false, NULL, NULL, NULL, NULL, NULL),
    -- Stage 6.3 Обробка
    ('f0000474-0000-0000-0000-000000000474', 'e0000123-0000-0000-0000-000000000123', 0, 'STEP_MESSAGE', 'ЗІЗ: Обробка гільзи', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000475-0000-0000-0000-000000000475', 'e0000123-0000-0000-0000-000000000123', 1, 'CHECKBOX', 'Засоби індивідуального захисту: захисні окуляри', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000476-0000-0000-0000-000000000476', 'e0000123-0000-0000-0000-000000000123', 2, 'CHECKBOX', 'Засоби індивідуального захисту: респіратор', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000477-0000-0000-0000-000000000477', 'e0000123-0000-0000-0000-000000000123', 3, 'CHECKBOX', 'Засоби індивідуального захисту: захисні навушники', NULL, false, NULL, NULL, NULL, NULL, NULL),
    -- Stage 7.1 Підготовка до примірки
    ('f0000478-0000-0000-0000-000000000478', 'e0000114-0000-0000-0000-000000000114', 2, 'DOCUMENT_LINK', 'Відкрити операційну карту', NULL, false, NULL, NULL, NULL, NULL, NULL),
    -- Stage 8.2 Фінальна примірка
    ('f0000479-0000-0000-0000-000000000479', 'e0000117-0000-0000-0000-000000000117', 1, 'CHECKBOX', 'Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички', NULL, false, NULL, NULL, NULL, NULL, NULL),
    -- Stage 9.1 Видача
    ('f0000480-0000-0000-0000-000000000480', 'e0000118-0000-0000-0000-000000000118', 0, 'STEP_MESSAGE', 'ЗІЗ: Видача протеза', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000481-0000-0000-0000-000000000481', 'e0000118-0000-0000-0000-000000000118', 1, 'CHECKBOX', 'Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички', NULL, false, NULL, NULL, NULL, NULL, NULL),
    -- Stage 10.1 Маркування
    ('f0000482-0000-0000-0000-000000000482', 'e0000120-0000-0000-0000-000000000120', 0, 'STEP_MESSAGE', 'ЗІЗ: Фіксація протеза', NULL, false, NULL, NULL, NULL, NULL, NULL),
    ('f0000483-0000-0000-0000-000000000483', 'e0000120-0000-0000-0000-000000000120', 1, 'CHECKBOX', 'Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички', NULL, false, NULL, NULL, NULL, NULL, NULL);

-- 9. Rollback — restore the prosth/039 draft tree
--rollback DELETE FROM prosthetics_template_elements WHERE id IN (SELECT id FROM prosthetics_template_elements WHERE step_id IN ('e0000121-0000-0000-0000-000000000121','e0000122-0000-0000-0000-000000000122','e0000123-0000-0000-0000-000000000123'));
--rollback DELETE FROM prosthetics_template_elements WHERE id IN ('f0000442-0000-0000-0000-000000000442','f0000443-0000-0000-0000-000000000443','f0000444-0000-0000-0000-000000000444','f0000445-0000-0000-0000-000000000445','f0000446-0000-0000-0000-000000000446','f0000447-0000-0000-0000-000000000447','f0000449-0000-0000-0000-000000000449','f0000450-0000-0000-0000-000000000450','f0000451-0000-0000-0000-000000000451','f0000452-0000-0000-0000-000000000452','f0000448-0000-0000-0000-000000000448','f0000453-0000-0000-0000-000000000453','f0000454-0000-0000-0000-000000000454','f0000455-0000-0000-0000-000000000455','f0000456-0000-0000-0000-000000000456','f0000457-0000-0000-0000-000000000457','f0000458-0000-0000-0000-000000000458','f0000459-0000-0000-0000-000000000459','f0000460-0000-0000-0000-000000000460','f0000461-0000-0000-0000-000000000461','f0000462-0000-0000-0000-000000000462','f0000463-0000-0000-0000-000000000463','f0000465-0000-0000-0000-000000000465','f0000466-0000-0000-0000-000000000466','f0000467-0000-0000-0000-000000000467','f0000468-0000-0000-0000-000000000468','f0000464-0000-0000-0000-000000000464','f0000469-0000-0000-0000-000000000469','f0000470-0000-0000-0000-000000000470','f0000471-0000-0000-0000-000000000471','f0000472-0000-0000-0000-000000000472','f0000473-0000-0000-0000-000000000473','f0000474-0000-0000-0000-000000000474','f0000475-0000-0000-0000-000000000475','f0000476-0000-0000-0000-000000000476','f0000477-0000-0000-0000-000000000477','f0000478-0000-0000-0000-000000000478','f0000479-0000-0000-0000-000000000479','f0000480-0000-0000-0000-000000000480','f0000481-0000-0000-0000-000000000481','f0000482-0000-0000-0000-000000000482','f0000483-0000-0000-0000-000000000483');
--rollback DELETE FROM prosthetics_template_steps WHERE id IN ('e0000121-0000-0000-0000-000000000121','e0000122-0000-0000-0000-000000000122','e0000123-0000-0000-0000-000000000123');
--rollback INSERT INTO prosthetics_template_elements (id, step_id, order_index, element_type, label, placeholder, required) VALUES ('f0000404-0000-0000-0000-000000000404','e0000104-0000-0000-0000-000000000104',1,'STEP_MESSAGE','Заповнений бланк вимірювань кроку 1.1 має бути показаний на екрані.',NULL,false), ('f0000414-0000-0000-0000-000000000414','e0000108-0000-0000-0000-000000000108',0,'STEP_MESSAGE','Нагадування: нітрилові рукавички; достовірне посилання на технологічну карту не задано.',NULL,false), ('f0000425-0000-0000-0000-000000000425','e0000114-0000-0000-0000-000000000114',0,'STEP_MESSAGE','Достовірне посилання на технологічну карту не задано.',NULL,false);
--rollback UPDATE prosthetics_template_elements SET step_id = 'e0000105-0000-0000-0000-000000000105', order_index = 2 WHERE id = 'f0000407-0000-0000-0000-000000000407';
--rollback UPDATE prosthetics_template_elements SET step_id = 'e0000110-0000-0000-0000-000000000110', order_index = 2 WHERE id = 'f0000418-0000-0000-0000-000000000418';
--rollback UPDATE prosthetics_template_elements SET step_id = 'e0000113-0000-0000-0000-000000000113', order_index = 2 WHERE id = 'f0000424-0000-0000-0000-000000000424';
--rollback UPDATE prosthetics_template_elements SET label = 'Нагадування: нітрилові рукавички' WHERE id = 'f0000400-0000-0000-0000-000000000400';
--rollback UPDATE prosthetics_template_elements SET label = 'Нагадування: нітрилові рукавички' WHERE id = 'f0000408-0000-0000-0000-000000000408';
--rollback UPDATE prosthetics_template_elements SET label = 'Нагадування: нітрилові рукавички' WHERE id = 'f0000419-0000-0000-0000-000000000419';
--rollback UPDATE prosthetics_template_elements SET label = 'Нагадування: нітрилові рукавички' WHERE id = 'f0000431-0000-0000-0000-000000000431';
--rollback UPDATE prosthetics_template_elements SET label = 'Негатив відповідає антропометричним даним' WHERE id = 'f0000402-0000-0000-0000-000000000402';
--rollback UPDATE prosthetics_template_elements SET label = 'Позитив відповідає заповненому бланку вимірювань' WHERE id = 'f0000405-0000-0000-0000-000000000405';
--rollback UPDATE prosthetics_template_elements SET label = 'Тестову гільзу сформовано', order_index = 1 WHERE id = 'f0000406-0000-0000-0000-000000000406';
--rollback UPDATE prosthetics_template_elements SET label = 'Краї заокруглено й відполіровано; отвір для примірки зроблено', order_index = 2 WHERE id = 'f0000407-0000-0000-0000-000000000407';
--rollback UPDATE prosthetics_template_elements SET label = 'Відповідність фактичним антропометричним даним перевірено', order_index = 1 WHERE id = 'f0000409-0000-0000-0000-000000000409';
--rollback UPDATE prosthetics_template_elements SET label = 'Відповідність прототипу текстовій вимозі технологічної карти підтверджено' WHERE id = 'f0000415-0000-0000-0000-000000000415';
--rollback UPDATE prosthetics_template_elements SET label = 'Посадку, функціональність і взаємне розташування елементів перевірено', order_index = 1 WHERE id = 'f0000416-0000-0000-0000-000000000416';
--rollback UPDATE prosthetics_template_elements SET label = 'Постійну внутрішню гільзу сформовано', order_index = 1 WHERE id = 'f0000417-0000-0000-0000-000000000417';
--rollback UPDATE prosthetics_template_elements SET label = 'Краї заокруглено й відполіровано', order_index = 2 WHERE id = 'f0000418-0000-0000-0000-000000000418';
--rollback UPDATE prosthetics_template_elements SET label = 'Відповідність фактичним даним перевірено', order_index = 1 WHERE id = 'f0000420-0000-0000-0000-000000000420';
--rollback UPDATE prosthetics_template_elements SET label = 'Задані осі для моделі підтверджено', order_index = 2 WHERE id = 'f0000421-0000-0000-0000-000000000421';
--rollback UPDATE prosthetics_template_elements SET label = 'Зовнішню несучу гільзу заламіновано', order_index = 1 WHERE id = 'f0000423-0000-0000-0000-000000000423';
--rollback UPDATE prosthetics_template_elements SET label = 'Краї заокруглено й відполіровано', order_index = 2 WHERE id = 'f0000424-0000-0000-0000-000000000424';
--rollback UPDATE prosthetics_template_elements SET label = 'Складання відповідно до текстової вимоги технологічної карти підтверджено' WHERE id = 'f0000426-0000-0000-0000-000000000426';
--rollback UPDATE prosthetics_template_elements SET label = 'Систему кріплення виготовлено та зафіксовано' WHERE id = 'f0000427-0000-0000-0000-000000000427';
--rollback UPDATE prosthetics_template_elements SET label = 'Заклепки не мають гострих країв і задирок' WHERE id = 'f0000428-0000-0000-0000-000000000428';
--rollback UPDATE prosthetics_template_elements SET label = 'Шарніри рухаються тихо й плавно' WHERE id = 'f0000429-0000-0000-0000-000000000429';
--rollback UPDATE prosthetics_template_elements SET label = 'Компоненти надійно з’єднані; протез готовий до налаштування' WHERE id = 'f0000430-0000-0000-0000-000000000430';
--rollback UPDATE prosthetics_template_elements SET label = 'Кріплення надійно зафіксовано', order_index = 1 WHERE id = 'f0000432-0000-0000-0000-000000000432';
--rollback UPDATE prosthetics_template_elements SET label = 'Екскурсію тяг і спрацьовування термінальних пристроїв перевірено', order_index = 2 WHERE id = 'f0000433-0000-0000-0000-000000000433';
--rollback UPDATE prosthetics_template_elements SET label = 'Пасивну ротацію кисті перевірено', order_index = 1 WHERE id = 'f0000434-0000-0000-0000-000000000434';
--rollback UPDATE prosthetics_template_elements SET label = 'М’які тканини не нависають і не затискаються при згинанні ліктя', order_index = 2 WHERE id = 'f0000435-0000-0000-0000-000000000435';
--rollback UPDATE prosthetics_template_elements SET label = 'Принцип дії протеза пояснено' WHERE id = 'f0000436-0000-0000-0000-000000000436';
--rollback UPDATE prosthetics_template_elements SET label = 'Заміни термінального девайса навчено' WHERE id = 'f0000437-0000-0000-0000-000000000437';
--rollback UPDATE prosthetics_template_elements SET label = 'Пасивної ротації навчено' WHERE id = 'f0000438-0000-0000-0000-000000000438';
--rollback UPDATE prosthetics_template_elements SET label = 'Протяжки при вдяганні навчено' WHERE id = 'f0000439-0000-0000-0000-000000000439';
--rollback UPDATE prosthetics_template_elements SET label = 'Фінальний зовнішній огляд виконано', order_index = 1 WHERE id = 'f0000440-0000-0000-0000-000000000440';
--rollback UPDATE prosthetics_template_elements SET label = 'Маркування нанесено', order_index = 2 WHERE id = 'f0000441-0000-0000-0000-000000000441';
--rollback UPDATE prosthetics_template_steps SET name = 'Термоформування та обробка тестової гільзи', order_index = 1, description = 'Підтвердіть формування гільзи, обробку країв та отвір для примірки.' WHERE id = 'e0000105-0000-0000-0000-000000000105';
--rollback UPDATE prosthetics_template_steps SET order_index = 2 WHERE id = 'e0000106-0000-0000-0000-000000000106';
--rollback UPDATE prosthetics_template_steps SET description = 'Чотири необов’язкові поля комплекту: кисть, гак, блок зап’ястя, бандаж. Формат складського листа не визначено.' WHERE id = 'e0000107-0000-0000-0000-000000000107';
--rollback UPDATE prosthetics_template_steps SET description = 'Підтвердіть відповідність прототипу текстовій вимозі технологічної карти; посилання не задано.' WHERE id = 'e0000108-0000-0000-0000-000000000108';
--rollback UPDATE prosthetics_template_steps SET name = 'Термоформування та обробка постійної внутрішньої гільзи', order_index = 1, description = 'Підтвердіть формування гільзи та обробку її країв.' WHERE id = 'e0000110-0000-0000-0000-000000000110';
--rollback UPDATE prosthetics_template_steps SET order_index = 2 WHERE id = 'e0000111-0000-0000-0000-000000000111';
--rollback UPDATE prosthetics_template_steps SET name = 'Ламінація та обробка зовнішньої несучої гільзи', order_index = 2, description = 'Підтвердіть ламінацію гільзи та обробку її країв.' WHERE id = 'e0000113-0000-0000-0000-000000000113';
--rollback UPDATE prosthetics_template_steps SET name = 'Складання протеза з постійними гільзами', description = 'Підтвердіть складання відповідно до текстової вимоги технологічної карти; посилання не задано.' WHERE id = 'e0000114-0000-0000-0000-000000000114';
--rollback UPDATE prosthetics_template_steps SET name = 'Виготовлення та встановлення кріплення', description = 'Підтвердіть виготовлення та фіксацію системи кріплення.' WHERE id = 'e0000115-0000-0000-0000-000000000115';
--rollback UPDATE prosthetics_template_steps SET description = 'Підтвердіть відсутність гострих країв і задирок, тихий плавний рух шарнірів, надійне з’єднання компонентів та готовність до налаштування.' WHERE id = 'e0000116-0000-0000-0000-000000000116';
--rollback UPDATE prosthetics_template_steps SET name = 'Фінальна примірка — налаштування кріплення на пацієнті', description = 'Підтвердіть надійну фіксацію кріплення, екскурсію тяг і спрацьовування термінальних пристроїв.' WHERE id = 'e0000117-0000-0000-0000-000000000117';
--rollback UPDATE prosthetics_template_stages SET name = 'Виготовлення та примірка тестової гільзи' WHERE id = 'd0000042-0000-0000-0000-000000000042';
--rollback UPDATE prosthetics_template_stages SET name = 'Формування комплектації та складання прототипу' WHERE id = 'd0000043-0000-0000-0000-000000000043';
--rollback UPDATE prosthetics_template_stages SET name = 'Виготовлення та примірка постійної внутрішньої гільзи' WHERE id = 'd0000044-0000-0000-0000-000000000044';
--rollback UPDATE prosthetics_template_stages SET name = 'Виготовлення моделі, ламінація та обробка зовнішньої гільзи' WHERE id = 'd0000045-0000-0000-0000-000000000045';
--rollback UPDATE prosthetics_template_stages SET name = 'Складання протеза та встановлення кріплення' WHERE id = 'd0000046-0000-0000-0000-000000000046';
--rollback UPDATE prosthetics_template_stages SET name = 'Остаточне складання та фінальна примірка' WHERE id = 'd0000047-0000-0000-0000-000000000047';
--rollback UPDATE prosthetics_template_stages SET name = 'Видача протеза та ввідне навчання' WHERE id = 'd0000048-0000-0000-0000-000000000048';
--rollback UPDATE prosthetics_template_stages SET name = 'Маркування протеза' WHERE id = 'd0000049-0000-0000-0000-000000000049';