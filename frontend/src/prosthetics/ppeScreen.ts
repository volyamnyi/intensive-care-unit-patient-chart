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
const UL02_OUTER_SOCKET_STAGE_ID = 'd0000045-0000-0000-0000-000000000045';
const UL02_FINAL_ASSEMBLY_STAGE_ID = 'd0000047-0000-0000-0000-000000000047';
const UL02_HANDOVER_STAGE_ID = 'd0000048-0000-0000-0000-000000000048';
const UL02_MARKING_STAGE_ID = 'd0000049-0000-0000-0000-000000000049';
const UL02_THERMOFORMING_STEP_ID = 'e0000105-0000-0000-0000-000000000105';
const UL02_INNER_SOCKET_THERMOFORMING_STEP_ID = 'e0000110-0000-0000-0000-000000000110';
const UL02_TEST_SOCKET_PROCESSING_STEP_ID = 'e0000121-0000-0000-0000-000000000121';
const UL02_INNER_SOCKET_PROCESSING_STEP_ID = 'e0000122-0000-0000-0000-000000000122';
const UL02_TEST_SOCKET_FITTING_STEP_ID = 'e0000106-0000-0000-0000-000000000106';
const UL02_PROTOTYPE_FITTING_STEP_ID = 'e0000109-0000-0000-0000-000000000109';
const UL02_INNER_SOCKET_FITTING_STEP_ID = 'e0000111-0000-0000-0000-000000000111';
export const UL02_MEASUREMENT_STEP_ID = 'e0000100-0000-0000-0000-000000000100';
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
/** Степові заголовки ЗІЗ-екрана, які заборонено повторювати в картці кроку. */
export const PPE_TITLE_PREFIX = /^\s*ЗІЗ\s*:\s*/i;

/**
 * Заголовок ЗІЗ-екрана з елемента-носія `ЗІЗ: <Заголовок>` (issue TP-UL-02).
 * Порожній хвіст дає порожній рядок — заголовок тоді береться з етапу.
 */
export const ppeScreenTitle = (label: string): string =>
  label.replace(PPE_TITLE_PREFIX, '').trim();

/** Фото ЗІЗ за фактичним набором засобів (порівняно з операційною картою). */
const PHOTO_NITRILE = '/ppe/non-sterile_gloves.png';
const PHOTO_NITRILE_RESPIRATOR = '/ppe/non-sterile_gloves_resp.png';
const PHOTO_GOGGLES_RESPIRATOR_EARMUFFS = '/ppe/goggles_resp_ears.png';
const PHOTO_LATEX_THERMAL_GLOVES = '/ppe/latex_thermal_gloves.png';
const PHOTO_NITRILE_LL = '/ppe/nitrile-gloves.png';

const PPE_PHOTOS: Record<
  string,
  { alt: string; caption: string }
> = {
  [PHOTO_NITRILE]: {
    alt: 'Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички',
    caption: 'Нестерильні оглядові нітрилові рукавички',
  },
  [PHOTO_NITRILE_RESPIRATOR]: {
    alt: 'Засоби індивідуального захисту: нестерильні нітрилові рукавички та респіратор',
    caption: 'Нестерильні рукавички, респіратор',
  },
  [PHOTO_GOGGLES_RESPIRATOR_EARMUFFS]: {
    alt: 'Засоби індивідуального захисту: захисні окуляри, респіратор, захисні навушники',
    caption: 'Захисні окуляри, респіратор, навушники',
  },
  [PHOTO_LATEX_THERMAL_GLOVES]: {
    alt: 'Засоби індивідуального захисту: латексні рукавички підвищеної міцності, м’які тканинні терморукавиці',
    caption: 'Латексні / тканинні терморукавиці',
  },
  [PHOTO_NITRILE_LL]: {
    alt: 'Засоби індивідуального захисту: нітрилові рукавички',
    caption: 'Нітрилові рукавички',
  },
};

const photo = (src: string): PpeScreenImage => ({
  src,
  alt: PPE_PHOTOS[src]?.alt ?? ppeDisplayLabel(src),
  caption: PPE_PHOTOS[src]?.caption ?? src,
});

const labelsMatch = (labels: string[], ...needles: string[]): boolean =>
  needles.every((needle) => labels.some((label) => label.includes(needle)));

/**
 * Обирає фото за набором засобів, а не за окремим пунктом: саме так
 * операційна карта показує один знімок Ірини на групу ЗІЗ. Порядок правил
 * від найспецифічнішого до загального.
 */
export const imagesForPpeItems = (labels: string[]): PpeScreenImage[] => {
  const normalized = labels.map((label) => label.toLowerCase());
  const hasAny = (...needles: string[]): boolean =>
    needles.some((needle) => normalized.some((label) => label.includes(needle)));

  // Ламінація: нітрилові рукавички разом із респіратором — окремий знімок.
  if (labelsMatch(normalized, 'нітрилові', 'респіратор') && !hasAny('окуляри')) {
    return [photo(PHOTO_NITRILE_RESPIRATOR)];
  }

  const images: PpeScreenImage[] = [];
  if (hasAny('окуляри', 'навушники')) {
    images.push(photo(PHOTO_GOGGLES_RESPIRATOR_EARMUFFS));
  }
  if (hasAny('латексні', 'терморукавиці')) {
    images.push(photo(PHOTO_LATEX_THERMAL_GLOVES));
  }
  if (hasAny('нітрилові')) {
    images.push(photo(PHOTO_NITRILE));
  }
  if (images.length > 0) return uniqueImages(images);
  // Невідомий набір — по одному фото на пункт, без дублікатів.
  return uniqueImages(
    labels
      .map((label) => imageForLabel(label))
      .filter((image): image is PpeScreenImage => image !== null),
  );
};

export function resolvePpeScreen({
  productType,
  stageId,
  stepId,
  elements,
}: ResolvePpeScreenInput): PpeScreenPlan | null {
  if (!isUpperLimbProductType(productType)) return null;
  const list = elements ?? [];

  const hideItemList = stageId === UL02_OUTER_SOCKET_STAGE_ID
    || stageId === UL02_FINAL_ASSEMBLY_STAGE_ID
    || stageId === UL02_HANDOVER_STAGE_ID
    || stageId === UL02_MARKING_STAGE_ID
    || stepId === UL02_THERMOFORMING_STEP_ID
    || stepId === UL02_INNER_SOCKET_THERMOFORMING_STEP_ID
    || stepId === UL02_TEST_SOCKET_PROCESSING_STEP_ID
    || stepId === UL02_INNER_SOCKET_PROCESSING_STEP_ID
    || stepId === UL02_TEST_SOCKET_FITTING_STEP_ID
    || stepId === UL02_PROTOTYPE_FITTING_STEP_ID
    || stepId === UL02_INNER_SOCKET_FITTING_STEP_ID
    || stepId === UL02_MEASUREMENT_STEP_ID;
  const titleMessage = list.find(
    (el) => el.elementType === 'STEP_MESSAGE' && PPE_TITLE_PREFIX.test(el.label),
  );
  const ppeCheckboxes = list.filter(
    // TP-UL-01 prototype fitting stores the glove label without the PPE prefix.
    (el) => el.elementType === 'CHECKBOX'
      && (isPpeCheckbox(el.label) || el.label === PPE_MEASUREMENT_GLOVES_LABEL),
  );
  if (ppeCheckboxes.length > 0) {
    const items = ppeCheckboxes.map((el) => ppeDisplayLabel(el.label));
    const explicitTitle = titleMessage ? ppeScreenTitle(titleMessage.label) : '';
    return {
      title: explicitTitle || ppeGroupHeader(stageId),
      text: 'Перед початком кроку переконайтеся, що використано засоби індивідуального захисту. Підтвердження фіксується натисканням кнопки «Готово».',
      images: imagesForPpeItems(items),
      items: hideItemList ? [] : items,
      ackKeys: ppeCheckboxes.map((el) => el.id),
      hiddenElementIds: [
        ...ppeCheckboxes.map((el) => el.id),
        ...(titleMessage ? [titleMessage.id] : []),
      ],
    };
  }
  if (titleMessage) {
    return {
      title: ppeScreenTitle(titleMessage.label) || ppeGroupHeader(stageId),
      text: 'Перед початком кроку переконайтеся, що використано засоби індивідуального захисту.',
      images: [],
      items: [],
      ackKeys: [],
      hiddenElementIds: [titleMessage.id],
    };
  }

  if (stepId === UL01_MEASUREMENT_STEP_ID) {
    return {
      title: 'Перевірте все необхідне',
      text: 'Перед вимірюванням підтвердіть засоби індивідуального захисту.',
      images: [MEASUREMENT_IMAGE],
      items: [],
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
      items: hideItemList ? [] : [PPE_MEASUREMENT_GLOVES_LABEL],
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