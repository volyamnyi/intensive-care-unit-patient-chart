/**
 * План окремого екрана «Засоби індивідуального захисту» (ЗІЗ) перед кроком
 * візарда для процесів верхньої кінцівки (`TP-UL-01`, `TP-UL-02`).
 *
 * Owner-рішення: ЗІЗ-зображення не повинні бути в рамці етапу/кроку — вони
 * показуються самостійним екраном **перед** кроком, а чекбокс підтвердження
 * замінено кнопкою «Готово» (як у решти кроків). Після «Готово» відкривається
 * сам крок без ЗІЗ-блоку.
 *
 * Чистий модуль без React: приймає снапшот кроку, повертає план або `null`.
 * `null` — екран не потрібен, крок рендериться як звичайно (це ж поведінка
 * для нижньої кінцівки та для легасі-снапшотів без `productType`).
 *
 * Контракт із бекендом: підтвердження ЗІЗ — це ті самі ключі значень кроку,
 * які раніше виставляли чекбокси (`ackKeys`). Вони надсилаються разом із
 * значеннями кроку, тому обов'язкові елементи снапшота лишаються задоволеними,
 * а PDF зберігає відмітку «Так».
 */

export const PPE_LABEL = 'Засоби індивідуального захисту';
export const PPE_LABEL_PREFIX = 'Засоби індивідуального захисту:';
/** Легасі-підпис без короткої назви пункту (лише префікс). */
export const PPE_LABEL_LEGACY = PPE_LABEL_PREFIX;

/** Чи це чекбокс групи ЗІЗ (довгий підпис із префіксом). */
export const isPpeCheckbox = (label: string): boolean =>
  label === PPE_LABEL_LEGACY || label.startsWith(PPE_LABEL_PREFIX);

/** Група ЗІЗ показує короткі назви пунктів — префікс уже в заголовку екрана. */
export const PPE_SHORT_LABELS: Record<string, string> = {
  'Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички':
    'Нестерильні оглядові нітрилові рукавички',
  'Засоби індивідуального захисту: захисні окуляри': 'Захисні окуляри',
  'Засоби індивідуального захисту: респіратор': 'Респіратор',
  'Засоби індивідуального захисту: захисні навушники': 'Захисні навушники',
  'Засоби індивідуального захисту: латексні рукавички підвищеної міцності':
    'Латексні рукавички підвищеної міцності',
  'Засоби індивідуального захисту: м’які тканинні терморукавиці':
    'М’які тканинні терморукавиці',
};

export const ppeDisplayLabel = (label: string): string =>
  PPE_SHORT_LABELS[label] ?? (label === PPE_LABEL_LEGACY ? PPE_LABEL : label);

/**
 * Заголовок ЗІЗ-блоку. Етап 3 (термоформування) має власний заголовок
 * («Обробка гільзи засоби індивідуального захисту»), решта — спільний.
 */
export const PPE_GROUP_HEADER_DEFAULT = PPE_LABEL;
export const PPE_GROUP_HEADER_BY_STAGE: Record<string, string> = {
  'd0000005-0000-0000-0000-000000000005': 'Обробка гільзи засоби індивідуального захисту',
};
export const ppeGroupHeader = (stageId?: string | null): string =>
  (stageId && PPE_GROUP_HEADER_BY_STAGE[stageId]) || PPE_GROUP_HEADER_DEFAULT;

export const PPE_IMAGE_BY_LABEL: Record<string, string | undefined> = {
  [PPE_LABEL]: '/ppe/non-sterile_gloves.png',
  [PPE_LABEL_LEGACY]: '/ppe/non-sterile_gloves.png',
  'Засоби індивідуального захисту: захисні окуляри': '/ppe/goggles_resp_ears.png',
  'Засоби індивідуального захисту: респіратор': '/ppe/goggles_resp_ears.png',
  'Засоби індивідуального захисту: захисні навушники': '/ppe/goggles_resp_ears.png',
  'Засоби індивідуального захисту: латексні рукавички підвищеної міцності':
    '/ppe/latex_thermal_gloves.png',
  'Засоби індивідуального захисту: м’які тканинні терморукавиці':
    '/ppe/latex_thermal_gloves.png',
};

export const PPE_ALT_BY_LABEL: Record<string, string> = {
  [PPE_LABEL]: 'Засоби індивідуального захисту (рукавички)',
  [PPE_LABEL_LEGACY]: 'Засоби індивідуального захисту (рукавички)',
  'Засоби індивідуального захисту: захисні окуляри':
    'Засоби індивідуального захисту: респіратор із захисним екраном (захисні окуляри, респіратор)',
  'Засоби індивідуального захисту: респіратор': 'Засоби індивідуального захисту: респіратор',
  'Засоби індивідуального захисту: захисні навушники':
    'Засоби індивідуального захисту: захисні навушники',
  'Засоби індивідуального захисту: латексні рукавички підвищеної міцності':
    'Латексні рукавички підвищеної міцності на руках медичної працівниці',
  'Засоби індивідуального захисту: м’які тканинні терморукавиці':
    'М’які тканинні терморукавиці на руках медичної працівниці',
};

/** Підписи під фото на екрані ЗІЗ (короткі, щоб не дублювати alt-текст). */
const PPE_CAPTION_BY_SRC: Record<string, string> = {
  '/ppe/non-sterile_gloves.png': 'Нестерильні оглядові нітрилові рукавички',
  '/ppe/goggles_resp_ears.png': 'Захисні окуляри, респіратор, навушники',
  '/ppe/latex_thermal_gloves.png': 'Латексні / тканинні терморукавиці',
  '/ppe/nitrile-gloves.png': 'Нітрилові рукавички',
};

/** Крок «Зняття мірок (з пацієнтом)» процесу TP-UL-01. */
export const UL01_MEASUREMENT_STEP_ID = 'e0000002-0000-0000-0000-000000000002';
/** Підтвердження ЗІЗ на кроці вимірювань TP-UL-01 (не елемент снапшота). */
export const PPE_MEASUREMENT_GLOVES_KEY = 'ppe-measurement-non-sterile-gloves';
export const PPE_MEASUREMENT_GLOVES_LABEL = 'Нестерильні оглядові нітрилові рукавички';

/** Текст-попередження для екрана ЗІЗ (той самий, що в банерах #294/#295). */
export const PPE_NITRILE_TEXT =
  'Роботу виконувати у штучних захисних рукавицях (нітрилові рукавички)!!!';

const NITRILE_IMAGE = {
  src: '/ppe/nitrile-gloves.png',
  alt: 'Засоби індивідуального захисту: нітрилові рукавички',
  caption: PPE_CAPTION_BY_SRC['/ppe/nitrile-gloves.png'],
};

const MEASUREMENT_IMAGE = {
  src: '/ppe/non-sterile_gloves.png',
  alt: 'Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички',
  caption: PPE_CAPTION_BY_SRC['/ppe/non-sterile_gloves.png'],
};

export interface PpeScreenImage {
  src: string;
  alt: string;
  caption: string;
}

export interface PpeScreenPlan {
  /** Заголовок екрана (без «КРОК N» — це не крок). */
  title: string;
  /** Головний текст-вимога. */
  text: string;
  images: PpeScreenImage[];
  /** Перелік пунктів ЗІЗ без чекбоксів (інформаційно). */
  items: string[];
  /** Ключі значень кроку, які виставляються в `true` після «Готово». */
  ackKeys: string[];
  /** Елементи снапшота, які НЕ рендеряться в картці кроку. */
  hiddenElementIds: string[];
}

export interface PpeScreenElement {
  id: string;
  elementType: string;
  label: string;
}

export interface ResolvePpeScreenInput {
  productType?: string | null;
  stageId?: string | null;
  stepId?: string | null;
  elements?: PpeScreenElement[] | null;
}

/** Верхня кінцівка — єдина область, де діє окремий екран ЗІЗ. */
export const isUpperLimbProductType = (productType?: string | null): boolean =>
  (productType ?? '').trim().toUpperCase() === 'UPPER_LIMB';

/** Чисте нагадування про нітрилові рукавички (без додаткового тексту). */
const PURE_NITRILE_REMINDER = /^\s*нагадування:\s*нітрилові\s+рукавички\.?\s*$/i;
const NITRILE_MENTION = /нітрилов/i;

const uniqueImages = (images: PpeScreenImage[]): PpeScreenImage[] => {
  const seen = new Set<string>();
  return images.filter((image) => {
    if (seen.has(image.src)) return false;
    seen.add(image.src);
    return true;
  });
};

const imageForLabel = (label: string): PpeScreenImage | null => {
  const src = PPE_IMAGE_BY_LABEL[label];
  if (!src) return null;
  return {
    src,
    alt: PPE_ALT_BY_LABEL[label] ?? ppeDisplayLabel(label),
    caption: PPE_CAPTION_BY_SRC[src] ?? ppeDisplayLabel(label),
  };
};

/**
 * Визначає план екрана ЗІЗ для поточного кроку.
 *
 * Пріоритет:
 *  1) чекбокси групи ЗІЗ у снапшоті (`TP-UL-01`, етапи 1/3/4/5/6/7/9/10/11);
 *  2) крок вимірювань `TP-UL-01` (жорстко закодоване підтвердження рукавичок);
 *  3) крок із текстовим нагадуванням про нітрилові рукавички (`TP-UL-02`).
 *
 * Повертає `null`, коли екран не потрібен.
 */
export function resolvePpeScreen({
  productType,
  stageId,
  stepId,
  elements,
}: ResolvePpeScreenInput): PpeScreenPlan | null {
  if (!isUpperLimbProductType(productType)) return null;
  const list = elements ?? [];

  const ppeCheckboxes = list.filter(
    (el) => el.elementType === 'CHECKBOX' && isPpeCheckbox(el.label),
  );
  if (ppeCheckboxes.length > 0) {
    const images = uniqueImages(
      ppeCheckboxes
        .map((el) => imageForLabel(el.label))
        .filter((image): image is PpeScreenImage => image !== null),
    );
    return {
      title: ppeGroupHeader(stageId),
      text: 'Перед початком кроку переконайтеся, що використано засоби індивідуального захисту. Підтвердження фіксується натисканням кнопки «Готово».',
      images,
      items: ppeCheckboxes.map((el) => ppeDisplayLabel(el.label)),
      ackKeys: ppeCheckboxes.map((el) => el.id),
      hiddenElementIds: ppeCheckboxes.map((el) => el.id),
    };
  }

  if (stepId === UL01_MEASUREMENT_STEP_ID) {
    return {
      title: 'Перевірте все необхідне',
      text: 'Перед вимірюванням підтвердіть засоби індивідуального захисту.',
      images: [MEASUREMENT_IMAGE],
      items: [PPE_MEASUREMENT_GLOVES_LABEL],
      ackKeys: [PPE_MEASUREMENT_GLOVES_KEY],
      hiddenElementIds: [],
    };
  }

  const nitrileMessage = list.find(
    (el) => el.elementType === 'STEP_MESSAGE' && NITRILE_MENTION.test(el.label),
  );
  if (nitrileMessage) {
    return {
      title: PPE_LABEL,
      text: PPE_NITRILE_TEXT,
      images: [NITRILE_IMAGE],
      items: [PPE_MEASUREMENT_GLOVES_LABEL],
      ackKeys: [],
      // Чисте нагадування вже показане на екрані — у картці воно зайве.
      // Змішане повідомлення (наприклад, із попередженням про посилання)
      // лишається в картці повністю, щоб не втратити інформацію.
      hiddenElementIds: PURE_NITRILE_REMINDER.test(nitrileMessage.label)
        ? [nitrileMessage.id]
        : [],
    };
  }

  return null;
}