import { describe, it, expect } from 'vitest';
import {
  isPpeCheckbox,
  isUpperLimbProductType,
  ppeDisplayLabel,
  ppeGroupHeader,
  PPE_MEASUREMENT_GLOVES_KEY,
  PPE_MEASUREMENT_GLOVES_LABEL,
  PPE_NITRILE_TEXT,
  resolvePpeScreen,
  UL01_MEASUREMENT_STEP_ID,
} from '@/prosthetics/ppeScreen';

const element = (
  id: string,
  label: string,
  elementType = 'CHECKBOX',
): { id: string; elementType: string; label: string } => ({ id, elementType, label });

const UL_MEASUREMENT_STEP = 'e0000100-0000-0000-0000-000000000100';

describe('ppeScreen: product type gate', () => {
  it('recognises only the upper-limb product type', () => {
    expect(isUpperLimbProductType('UPPER_LIMB')).toBe(true);
    expect(isUpperLimbProductType(' upper_limb ')).toBe(true);
    expect(isUpperLimbProductType('LOWER_LIMB')).toBe(false);
    expect(isUpperLimbProductType(null)).toBe(false);
    expect(isUpperLimbProductType(undefined)).toBe(false);
    expect(isUpperLimbProductType('')).toBe(false);
  });

  it('never builds a screen for the lower limb or a legacy snapshot', () => {
    const elements = [
      element('f-1', 'Засоби індивідуального захисту: захисні окуляри'),
    ];
    expect(
      resolvePpeScreen({ productType: 'LOWER_LIMB', stepId: 'step-1', elements }),
    ).toBeNull();
    expect(resolvePpeScreen({ productType: null, stepId: 'step-1', elements })).toBeNull();
  });
});

describe('ppeScreen: PPE checkbox group (TP-UL-01)', () => {
  const elements = [
    element('f-1', 'Засоби індивідуального захисту: захисні окуляри'),
    element('f-2', 'Засоби індивідуального захисту: респіратор'),
    element('f-3', 'Засоби індивідуального захисту: захисні навушники'),
    element('f-4', 'Засоби індивідуального захисту: м’які тканинні терморукавиці'),
    element('f-5', 'Гільза сформована'),
    element('m-1', 'Повідомлення', 'STEP_MESSAGE'),
  ];

  it('collects items, acknowledgment keys and the elements to hide', () => {
    const plan = resolvePpeScreen({ productType: 'UPPER_LIMB', stepId: 'step-1', elements });
    expect(plan).not.toBeNull();
    expect(plan!.items).toEqual([
      'Захисні окуляри',
      'Респіратор',
      'Захисні навушники',
      'М’які тканинні терморукавиці',
    ]);
    expect(plan!.ackKeys).toEqual(['f-1', 'f-2', 'f-3', 'f-4']);
    expect(plan!.hiddenElementIds).toEqual(['f-1', 'f-2', 'f-3', 'f-4']);
    // The non-PPE checkbox and the message stay inside the step.
    expect(plan!.hiddenElementIds).not.toContain('f-5');
    expect(plan!.hiddenElementIds).not.toContain('m-1');
  });

  it('deduplicates images shared by several PPE items', () => {
    const plan = resolvePpeScreen({ productType: 'UPPER_LIMB', stepId: 'step-1', elements });
    const sources = plan!.images.map((image) => image.src);
    expect(sources).toEqual(['/ppe/goggles_resp_ears.png', '/ppe/latex_thermal_gloves.png']);
    expect(new Set(sources).size).toBe(sources.length);
  });

  it('uses the stage-specific header on the thermoforming stage', () => {
    const plan = resolvePpeScreen({
      productType: 'UPPER_LIMB',
      stageId: 'd0000005-0000-0000-0000-000000000005',
      stepId: 'step-1',
      elements,
    });
    expect(plan!.title).toBe('Обробка гільзи засоби індивідуального захисту');
    expect(ppeGroupHeader()).toBe('Засоби індивідуального захисту');
  });
});

describe('ppeScreen: TP-UL-01 measurement step', () => {
  it('shows the nitrile photo and confirms the hardcoded gloves key', () => {
    const plan = resolvePpeScreen({
      productType: 'UPPER_LIMB',
      stepId: UL01_MEASUREMENT_STEP_ID,
      elements: [element('m-1', 'Повідомлення', 'STEP_MESSAGE')],
    });
    expect(plan).not.toBeNull();
    expect(plan!.title).toBe('Перевірте все необхідне');
    expect(plan!.ackKeys).toEqual([PPE_MEASUREMENT_GLOVES_KEY]);
    expect(plan!.items).toEqual([PPE_MEASUREMENT_GLOVES_LABEL]);
    expect(plan!.images.map((image) => image.src)).toEqual(['/ppe/non-sterile_gloves.png']);
    // Nothing is a DB element here, so nothing is hidden from the card.
    expect(plan!.hiddenElementIds).toEqual([]);
  });
});

describe('ppeScreen: TP-UL-02 nitrile reminder', () => {
  it('adds the nitrile photo and hides a pure reminder message', () => {
    const plan = resolvePpeScreen({
      productType: 'UPPER_LIMB',
      stepId: UL_MEASUREMENT_STEP,
      elements: [element('m-1', 'Нагадування: нітрилові рукавички', 'STEP_MESSAGE')],
    });
    expect(plan).not.toBeNull();
    expect(plan!.text).toBe(PPE_NITRILE_TEXT);
    expect(plan!.images.map((image) => image.src)).toEqual(['/ppe/nitrile-gloves.png']);
    expect(plan!.items).toEqual([PPE_MEASUREMENT_GLOVES_LABEL]);
    expect(plan!.ackKeys).toEqual([]);
    expect(plan!.hiddenElementIds).toEqual(['m-1']);
  });

  it('keeps a mixed message (with extra warnings) inside the step', () => {
    const plan = resolvePpeScreen({
      productType: 'UPPER_LIMB',
      stepId: 'e0000108-0000-0000-0000-000000000108',
      elements: [
        element(
          'm-1',
          'Нагадування: нітрилові рукавички; достовірне посилання на технологічну карту не задано.',
          'STEP_MESSAGE',
        ),
      ],
    });
    expect(plan).not.toBeNull();
    expect(plan!.hiddenElementIds).toEqual([]);
  });

  it('returns no screen for an upper-limb step without PPE content', () => {
    expect(
      resolvePpeScreen({
        productType: 'UPPER_LIMB',
        stepId: 'e0000101-0000-0000-0000-000000000101',
        elements: [element('f-9', 'Гільза сформована')],
      }),
    ).toBeNull();
  });
});

describe('ppeScreen: «ЗІЗ:» title carrier (TP-UL-02 operation card)', () => {
  const nitrile = element(
    'f-1',
    'Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички',
  );

  it('takes the screen title from the message and hides it from the card', () => {
    const plan = resolvePpeScreen({
      productType: 'UPPER_LIMB',
      stepId: 'e0000105-0000-0000-0000-000000000105',
      elements: [element('m-1', 'ЗІЗ: Термоформування', 'STEP_MESSAGE'), nitrile],
    });
    expect(plan!.title).toBe('Термоформування');
    expect(plan!.hiddenElementIds).toEqual(['f-1', 'm-1']);
  });

  it('falls back to the stage header when the message has no title', () => {
    const plan = resolvePpeScreen({
      productType: 'UPPER_LIMB',
      stageId: 'd0000005-0000-0000-0000-000000000005',
      stepId: 'step-1',
      elements: [element('m-1', 'ЗІЗ: ', 'STEP_MESSAGE'), nitrile],
    });
    expect(plan!.title).toBe('Обробка гільзи засоби індивідуального захисту');
  });

  it('picks the photo by the actual PPE set, matching the operation card', () => {
    const photoFor = (...labels: string[]) =>
      resolvePpeScreen({
        productType: 'UPPER_LIMB',
        stepId: 'step-1',
        elements: labels.map((label, index) => element(`p-${index}`, label)),
      })!.images.map((image) => image.src);

    expect(photoFor('Засоби індивідуального захисту: м’які тканинні терморукавиці',
      'Засоби індивідуального захисту: латексні рукавички підвищеної міцності'))
      .toEqual(['/ppe/latex_thermal_gloves.png']);
    expect(photoFor('Засоби індивідуального захисту: захисні окуляри',
      'Засоби індивідуального захисту: респіратор',
      'Засоби індивідуального захисту: захисні навушники'))
      .toEqual(['/ppe/goggles_resp_ears.png']);
    expect(photoFor('Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички',
      'Засоби індивідуального захисту: респіратор'))
      .toEqual(['/ppe/non-sterile_gloves_resp.png']);
    expect(photoFor('Засоби індивідуального захисту: нестерильні оглядові нітрилові рукавички'))
      .toEqual(['/ppe/non-sterile_gloves.png']);
  });
});

describe('ppeScreen: helpers', () => {
  it('detects and shortens PPE labels', () => {
    expect(isPpeCheckbox('Засоби індивідуального захисту:')).toBe(true);
    expect(isPpeCheckbox('Засоби індивідуального захисту: респіратор')).toBe(true);
    expect(isPpeCheckbox('Гільза сформована')).toBe(false);
    expect(ppeDisplayLabel('Засоби індивідуального захисту: респіратор')).toBe('Респіратор');
    expect(ppeDisplayLabel('Гільза сформована')).toBe('Гільза сформована');
  });
});