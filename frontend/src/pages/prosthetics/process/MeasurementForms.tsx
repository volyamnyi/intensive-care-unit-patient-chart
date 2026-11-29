import { useId, type CSSProperties, type ReactNode } from 'react';
import { Checkbox } from '@/components/ui/checkbox';
import { UpperLimbStumpDiagram } from '@/pages/prosthetics/process/UpperLimbStumpDiagram';

/**
 * Upper-limb measurement blank for «Зняття мірок (з пацієнтом)» — shared by
 * TP-UL-01 (e0000002) and TP-UL-02 (e0000100), issue #489.
 *
 * Layout (the reference blank):
 *  - side selector above the blank (R / L / BILATERAL, exclusive);
 *  - left tall panel: form1.png + 10 diagram fields;
 *  - right top panel: new stump schematic + 5 inputs (2 squares + 3 circles),
 *    a second view of five of the same 7 diagram keys;
 *  - right bottom panel: form2.png + the same 7 diagram fields as before;
 *  - four optional millimetre fields below the blank.
 *
 * Every graphic panel carries its own inputs. The two right-hand panels share
 * the 5 overlapping keys, so typing in either view updates both; the
 * accessible name of the top view carries a «схема кукси» suffix.
 *
 * Transition rule: the step completes when at least MIN_MEASUREMENT_VALUES
 * diagram fields are filled (enforced by the backend validator). The
 * amputation side and the four additional millimetre fields are optional and
 * never count towards that threshold.
 */

export const MIN_MEASUREMENT_VALUES = 3;

/** Step display names (current + legacy snapshot) that render the measurement forms. */
export const MEASUREMENT_FORMS_STEP_NAMES = new Set(['Вимірювання кукси', 'Зняття мірок (з пацієнтом)']);

/**
 * Backend contract (issue #488) — keep these keys in sync with
 * FlowInstanceService.UPPER_LIMB_SIDE_KEY / UPPER_LIMB_EXTRA_MEASUREMENT_KEYS
 * and ProstheticsPdfService.MEASUREMENT_KEY_LABELS.
 */
export const UPPER_LIMB_SIDE_KEY = 'amputation_side';
/** Values accepted from legacy records; new input only offers R and L. */
export const UPPER_LIMB_SIDES = ['R', 'L', 'BILATERAL'] as const;
/** Dropdown options — «Білатеральний» is a separate checkbox. */
export const UPPER_LIMB_SIDE_OPTIONS = ['R', 'L'] as const;
/** Separate bilateral flag (issue #494 follow-up). */
export const UPPER_LIMB_BILATERAL_KEY = 'bilateral';
export type UpperLimbSide = (typeof UPPER_LIMB_SIDES)[number];

export const UPPER_LIMB_MEASUREMENT_STEP_IDS = [
  'e0000002-0000-0000-0000-000000000002', // TP-UL-01
  'e0000100-0000-0000-0000-000000000100', // TP-UL-02
] as const;

export interface UpperLimbExtraFieldDef {
  key: string;
  label: string;
}

/** Four optional millimetre fields below the blank (issue #488). */
export const UPPER_LIMB_EXTRA_FIELDS: UpperLimbExtraFieldDef[] = [
  {
    key: 'contralateral_forearm_length_mm',
    label: 'Довжина передпліччя контрлатеральної кінцівки (мм)',
  },
  {
    key: 'contralateral_palm_circumference_mm',
    label: "Обхват п'ястка контрлатеральної кінцівки (мм)",
  },
  {
    key: 'epicondyle_cross_section_mm',
    label: 'Поперечний переріз в зоні надвиростків (мм)',
  },
  {
    key: 'above_epicondyle_cross_section_mm',
    label: 'Поперечний переріз в зоні над надвиростками (мм)',
  },
];

const SIDE_LABELS: Record<UpperLimbSide, string> = {
  R: 'Права (R)',
  L: 'Ліва (L)',
  BILATERAL: 'Білатеральний',
};

/** Exact ink/accent from the reference Lovable sheet. */
const SHEET_INK = 'oklch(0.32 0.008 260)';
const SHEET_ACCENT = 'oklch(0.62 0.13 55)';

interface MeasurementFieldDef {
  key: string;
  label: string;
  shape: 'circle' | 'square';
  top: number;
  left: number;
  w: number;
  h: number;
}

/**
 * Left panel fields (form1.png, 295×523). The array order is the logical
 * reading order for Tab, not “all circles, then all squares”.
 */
const FORM_1_FIELDS: MeasurementFieldDef[] = [
  { key: 'chest_circumference', label: 'Обхват грудей', shape: 'circle', top: 4, left: 23, w: 51, h: 50 },
  { key: 'axilla_circumference', label: 'Обхват пахви', shape: 'circle', top: 111, left: 81, w: 52, h: 50 },
  { key: 'acromion_to_epicondyle', label: 'Акроміон — надвиросток', shape: 'square', top: 178, left: 23, w: 50, h: 48 },
  { key: 'axilla_to_epicondyle', label: 'Пахва — надвиросток', shape: 'square', top: 178, left: 223, w: 50, h: 48 },
  { key: 'epicondyle_circumference', label: 'Обхват надвиростків', shape: 'circle', top: 242, left: 81, w: 52, h: 50 },
  { key: 'forearm_circumference', label: 'Обхват передпліччя', shape: 'circle', top: 336, left: 81, w: 52, h: 50 },
  { key: 'epicondyle_to_thumb_tip', label: 'Надвиросток — кінчик великого пальця', shape: 'square', top: 336, left: 23, w: 50, h: 48 },
  { key: 'epicondyle_to_styloid', label: 'Надвиросток — шилоподібний відросток', shape: 'square', top: 336, left: 223, w: 50, h: 48 },
  { key: 'styloid_circumference', label: 'Обхват шилоподібного відростка', shape: 'circle', top: 400, left: 81, w: 52, h: 50 },
  { key: 'styloid_to_thumb_tip', label: 'Шилоподібний відросток — кінчик великого пальця', shape: 'square', top: 437, left: 223, w: 50, h: 48 },
];

/**
 * Right-bottom panel fields (form2.png, 343×264) — the same 7 interactive
 * fields as before the redesign. The top-right panel is a second interactive
 * view of five of these keys.
 */
const FORM_2_FIELDS: MeasurementFieldDef[] = [
  { key: 'forearm_width', label: 'Ширина передпліччя', shape: 'square', top: 61, left: 66, w: 56, h: 56 },
  { key: 'cast_height_at_epicondyle', label: 'Висота гіпсу на надвиростку', shape: 'square', top: 61, left: 225, w: 57, h: 56 },
  { key: 'proximal_circumference', label: 'Проксимальний обхват', shape: 'circle', top: 4, left: 280, w: 57, h: 57 },
  { key: 'distal_circumference', label: 'Дистальний обхват', shape: 'circle', top: 110, left: 280, w: 57, h: 58 },
  { key: 'distal_forearm_circumference', label: 'Дистальний обхват передпліччя', shape: 'circle', top: 204, left: 6, w: 58, h: 59 },
  { key: 'mid_forearm_circumference', label: 'Обхват середньої третини передпліччя', shape: 'circle', top: 205, left: 64, w: 58, h: 58 },
  { key: 'proximal_forearm_circumference', label: 'Проксимальний обхват передпліччя', shape: 'circle', top: 204, left: 125, w: 58, h: 59 },
];

/**
 * Right-top panel — a second interactive view of five FORM_2 keys, copied
 * 1:1 from the reference Lovable `section.measure-sheet-third` (335×260):
 * two squares + three circles at the exact reference positions. Values are
 * shared with FORM_2_FIELDS; the DOM order and accessible names distinguish
 * the two views. The two remaining FORM_2 circles stay only on the bottom
 * form (proximal/distal circumference), so no key is lost.
 */
const STUMP_FIELDS: MeasurementFieldDef[] = [
  { key: 'forearm_width', label: 'Ширина передпліччя', shape: 'square', top: 143, left: 37, w: 53, h: 53 },
  { key: 'cast_height_at_epicondyle', label: 'Висота гіпсу на надвиростку', shape: 'square', top: 106, left: 246, w: 52, h: 54 },
  { key: 'proximal_forearm_circumference', label: 'Проксимальний обхват передпліччя', shape: 'circle', top: 88, left: 182, w: 53, h: 54 },
  { key: 'mid_forearm_circumference', label: 'Обхват середньої третини передпліччя', shape: 'circle', top: 140, left: 182, w: 53, h: 54 },
  { key: 'distal_forearm_circumference', label: 'Дистальний обхват передпліччя', shape: 'circle', top: 193, left: 182, w: 53, h: 54 },
];

/** Unique keys used by the transition counter (the top view duplicates 5 of them). */
const ALL_FIELDS = [...FORM_1_FIELDS, ...FORM_2_FIELDS];

function stringValue(values: Record<string, unknown>, key: string): string {
  const value = values[key];
  return typeof value === 'string' ? value : '';
}

function sanitizeNumeric(value: string): string {
  return value.replace(/[^\d.,]/g, '');
}

function fieldStyle(
  f: MeasurementFieldDef,
  panelW: number,
  panelH: number,
  borderWidth = 1,
): CSSProperties {
  return {
    position: 'absolute',
    top: `${(f.top / panelH) * 100}%`,
    left: `${(f.left / panelW) * 100}%`,
    width: `${(f.w / panelW) * 100}%`,
    height: `${(f.h / panelH) * 100}%`,
    borderRadius: f.shape === 'circle' ? '50%' : 0,
    borderColor: SHEET_INK,
    borderWidth,
    backgroundColor: 'oklch(1 0 0)',
    color: SHEET_INK,
    fontFamily: '"Segoe UI", "Helvetica Neue", Arial, sans-serif',
    fontSize: 15,
    fontWeight: 400,
    lineHeight: 1,
    boxSizing: 'border-box',
  };
}

/** Number of measurement fields with a non-blank value (transition rule input). */
export function countFilledMeasurementValues(values: Record<string, unknown>): number {
  return ALL_FIELDS.filter((f) => {
    const v = values[f.key];
    return typeof v === 'string' && v.trim() !== '';
  }).length;
}

export function MeasurementForms({
  values,
  onChange,
  disabled = false,
}: {
  values: Record<string, unknown>;
  onChange: (key: string, value: unknown) => void;
  disabled?: boolean;
}) {
  const sideGroupId = useId();
  const bilateralId = `${sideGroupId}-bilateral`;
  const rawSide = values[UPPER_LIMB_SIDE_KEY];
  // Issue #494 follow-up (TP-UL-02 card): the side is a dropdown limited to
  // R/L, while BILATERAL is a separate checkbox. A legacy record that stored
  // `amputation_side = BILATERAL` still renders the checkbox as checked.
  const selectedSide =
    typeof rawSide === 'string' && (UPPER_LIMB_SIDE_OPTIONS as readonly string[]).includes(rawSide)
      ? rawSide
      : '';
  const bilateralChecked = values[UPPER_LIMB_BILATERAL_KEY] === true || rawSide === 'BILATERAL';

  const renderPanel = (
    background: ReactNode,
    panelW: number,
    panelH: number,
    fields: MeasurementFieldDef[],
    labelSuffix = '',
    borderWidth = 1,
  ) => (
    <div
      className="relative w-full"
      style={{ containerType: 'inline-size', aspectRatio: `${panelW} / ${panelH}` }}
    >
      {background}
      {fields.map((f) => (
        <input
          key={`${labelSuffix}-${f.key}`}
          type="text"
          inputMode="decimal"
          autoComplete="off"
          className="diagram-input measure-field disabled:opacity-60"
          aria-label={labelSuffix ? `${f.label} (${labelSuffix})` : f.label}
          title={f.label}
          value={stringValue(values, f.key)}
          disabled={disabled}
          onChange={(e) => onChange(f.key, sanitizeNumeric(e.target.value))}
          style={fieldStyle(f, panelW, panelH, borderWidth)}
        />
      ))}
    </div>
  );

  return (
    <div className="mx-auto w-full max-w-[720px] space-y-3">
      <style>{`
        .measure-field:focus {
          border-color: ${SHEET_INK} !important;
          background-color: oklch(1 0 0) !important;
          box-shadow: none !important;
        }
        .measure-field:focus-visible {
          border-color: ${SHEET_ACCENT} !important;
          box-shadow: 0 0 0 1px ${SHEET_ACCENT} !important;
        }
      `}</style>
      <div
        data-testid="upper-limb-side-group"
        role="group"
        aria-label="Сторона ампутації"
        className="flex flex-wrap items-center justify-center gap-x-8 gap-y-3"
      >
        <div className="flex flex-wrap items-center gap-2 text-sm text-foreground">
          <span className="font-medium">Сторона ампутації (R - права; L - ліва):</span>
          <select
            aria-label="Сторона ампутації (R - права; L - ліва)"
            value={selectedSide}
            disabled={disabled}
            onChange={(e) => onChange(UPPER_LIMB_SIDE_KEY, e.target.value)}
            className="min-w-[170px] border-0 border-b border-foreground/40 bg-transparent px-1 py-1 text-sm text-foreground outline-none transition-colors focus:border-ring disabled:cursor-not-allowed disabled:opacity-60"
          >
            <option value="">Оберіть сторону</option>
            {UPPER_LIMB_SIDE_OPTIONS.map((code) => (
              <option key={code} value={code}>
                {SIDE_LABELS[code]}
              </option>
            ))}
          </select>
        </div>
        <label
          htmlFor={bilateralId}
          className={`flex items-center gap-2 text-sm text-foreground ${
            disabled ? 'cursor-not-allowed opacity-60' : 'cursor-pointer'
          }`}
        >
          <Checkbox
            id={bilateralId}
            checked={bilateralChecked}
            onCheckedChange={(checked) => onChange(UPPER_LIMB_BILATERAL_KEY, checked === true)}
            disabled={disabled}
            className="border-foreground/40"
          />
          <span>Білатеральний</span>
        </label>
      </div>

      <section
        aria-label="Бланк замірів передпліччя"
        className="overflow-hidden rounded-lg border border-border bg-card"
      >
        <div className="grid grid-cols-1 md:grid-cols-[minmax(0,295fr)_minmax(0,343fr)]">
          <div
            data-testid="upper-limb-form1-panel"
            className="border-b border-border md:border-r md:border-b-0"
          >
            {renderPanel(
              <img
                src="/measurement/form1.png"
                alt="Схема вимірювання руки: кола обхватів та квадрати довжин"
                className="block h-full w-full select-none"
                draggable={false}
              />,
              295,
              523,
              FORM_1_FIELDS,
            )}
          </div>
          <div className="grid grid-rows-2">
            <div
              data-testid="upper-limb-stump-panel"
              className="border-b border-border"
            >
              {renderPanel(
                <UpperLimbStumpDiagram className="pointer-events-none absolute inset-0 h-full w-full" />,
                335,
                260,
                STUMP_FIELDS,
                'схема кукси',
                2,
              )}
            </div>
            <div data-testid="upper-limb-form2-panel" className="relative bg-card">
              {renderPanel(
                <img
                  src="/measurement/form2.png"
                  alt="Схема контролю надвиростків на гіпсі"
                  className="block h-full w-full object-contain"
                  draggable={false}
                />,
                343,
                264,
                FORM_2_FIELDS,
              )}
            </div>
          </div>
        </div>
      </section>

      <div className="space-y-2">
        <p className="text-xs text-muted-foreground">Усі чотири поля — у міліметрах (мм).</p>
        {UPPER_LIMB_EXTRA_FIELDS.map((field) => (
          <label
            key={field.key}
            className="flex flex-col gap-1 sm:flex-row sm:items-end sm:gap-3"
          >
            <span className="shrink-0 text-sm text-foreground">{field.label}</span>
            <input
              type="text"
              inputMode="decimal"
              autoComplete="off"
              aria-label={field.label}
              title={field.label}
              value={stringValue(values, field.key)}
              disabled={disabled}
              onChange={(e) => onChange(field.key, sanitizeNumeric(e.target.value))}
              className="w-full border-0 border-b border-foreground/40 bg-transparent px-1 py-1 text-sm outline-none transition-colors focus:border-ring disabled:cursor-not-allowed disabled:opacity-60 sm:w-auto sm:min-w-0 sm:flex-1"
            />
          </label>
        ))}
      </div>
    </div>
  );
}