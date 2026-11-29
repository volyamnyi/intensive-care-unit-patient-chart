import { useState } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, within } from '@testing-library/react';
import {
  MeasurementForms,
  UPPER_LIMB_EXTRA_FIELDS,
  UPPER_LIMB_SIDE_KEY,
  countFilledMeasurementValues,
} from '@/pages/prosthetics/process/MeasurementForms';

/**
 * Issue #489: the upper-limb blank is shared by TP-UL-01 and TP-UL-02.
 * These tests pin the three-panel structure, the exclusive side selector and
 * the four optional millimetre fields; the backend contract is covered by
 * TpUlMeasurementValidationUnitTest and UpperLimbMeasurementIntegrationTest.
 */

const DIAGRAM_KEYS = [
  'chest_circumference',
  'axilla_circumference',
  'epicondyle_circumference',
  'forearm_circumference',
  'styloid_circumference',
  'acromion_to_epicondyle',
  'epicondyle_to_thumb_tip',
  'axilla_to_epicondyle',
  'epicondyle_to_styloid',
  'styloid_to_thumb_tip',
  'forearm_width',
  'cast_height_at_epicondyle',
  'proximal_circumference',
  'distal_circumference',
  'distal_forearm_circumference',
  'mid_forearm_circumference',
  'proximal_forearm_circumference',
];

const FORM_2_LABELS = [
  'Ширина передпліччя',
  'Висота гіпсу на надвиростку',
  'Проксимальний обхват',
  'Дистальний обхват',
  'Дистальний обхват передпліччя',
  'Обхват середньої третини передпліччя',
  'Проксимальний обхват передпліччя',
];

function Harness({
  initialValues = {},
  disabled = false,
}: {
  initialValues?: Record<string, unknown>;
  disabled?: boolean;
}) {
  const [values, setValues] = useState<Record<string, unknown>>(initialValues);
  return (
    <MeasurementForms
      values={values}
      onChange={(key, value) => setValues((prev) => ({ ...prev, [key]: value }))}
      disabled={disabled}
    />
  );
}

describe('MeasurementForms — upper-limb blank (#489)', () => {
  it('renders the side selector, three panels, 22 diagram inputs (17 keys) and 4 mm fields', () => {
    render(<MeasurementForms values={{}} onChange={vi.fn()} />);

    expect(screen.getByRole('group', { name: 'Сторона ампутації' })).toBeInTheDocument();
    expect(screen.getByRole('checkbox', { name: 'Права (R)' })).toBeInTheDocument();
    expect(screen.getByRole('checkbox', { name: 'Ліва (L)' })).toBeInTheDocument();
    expect(screen.getByRole('checkbox', { name: 'Білатеральний' })).toBeInTheDocument();

    expect(screen.getByAltText('Схема вимірювання руки: кола обхватів та квадрати довжин')).toBeInTheDocument();
    expect(screen.getByRole('img', { name: 'Схема вимірювань кукси передпліччя' })).toBeInTheDocument();
    expect(screen.getByAltText('Схема контролю надвиростків на гіпсі')).toBeInTheDocument();

    // 10 + 5 (top view: 2 squares + 3 circles) + 7 (bottom view).
    expect(document.querySelectorAll('input.diagram-input')).toHaveLength(22);

    const form1Panel = screen.getByTestId('upper-limb-form1-panel');
    const stumpPanel = screen.getByTestId('upper-limb-stump-panel');
    const form2Panel = screen.getByTestId('upper-limb-form2-panel');
    expect(within(form1Panel).getAllByRole('textbox')).toHaveLength(10);
    expect(within(stumpPanel).getAllByRole('textbox')).toHaveLength(5);
    expect(within(form2Panel).getAllByRole('textbox')).toHaveLength(7);
    expect(
      within(stumpPanel).getByLabelText('Ширина передпліччя (схема кукси)'),
    ).toBeInTheDocument();
    for (const label of FORM_2_LABELS) {
      expect(within(form2Panel).getByLabelText(label)).toBeInTheDocument();
    }

    for (const field of UPPER_LIMB_EXTRA_FIELDS) {
      expect(screen.getByLabelText(field.label)).toBeInTheDocument();
    }
    expect(screen.getByText('Усі чотири поля — у міліметрах (мм).')).toBeInTheDocument();
  });

  it('keeps exactly one side selected and clears it on a repeated click', () => {
    render(<Harness />);

    const right = screen.getByRole('checkbox', { name: 'Права (R)' });
    const left = screen.getByRole('checkbox', { name: 'Ліва (L)' });
    const bilateral = screen.getByRole('checkbox', { name: 'Білатеральний' });

    fireEvent.click(right);
    expect(right).toHaveAttribute('aria-checked', 'true');
    expect(left).toHaveAttribute('aria-checked', 'false');
    expect(bilateral).toHaveAttribute('aria-checked', 'false');

    fireEvent.click(left);
    expect(right).toHaveAttribute('aria-checked', 'false');
    expect(left).toHaveAttribute('aria-checked', 'true');
    expect(bilateral).toHaveAttribute('aria-checked', 'false');

    fireEvent.click(bilateral);
    expect(right).toHaveAttribute('aria-checked', 'false');
    expect(left).toHaveAttribute('aria-checked', 'false');
    expect(bilateral).toHaveAttribute('aria-checked', 'true');

    fireEvent.click(bilateral);
    expect(bilateral).toHaveAttribute('aria-checked', 'false');
  });

  it('reports an empty side when the selected option is cleared', () => {
    const onChange = vi.fn();
    render(<MeasurementForms values={{ [UPPER_LIMB_SIDE_KEY]: 'R' }} onChange={onChange} />);

    fireEvent.click(screen.getByRole('checkbox', { name: 'Права (R)' }));
    expect(onChange).toHaveBeenCalledWith(UPPER_LIMB_SIDE_KEY, '');
  });

  it('restores a stored side and tolerates legacy values without new keys', () => {
    render(
      <MeasurementForms
        values={{ [UPPER_LIMB_SIDE_KEY]: 'L', chest_circumference: '18' }}
        onChange={vi.fn()}
      />,
    );

    expect(screen.getByRole('checkbox', { name: 'Права (R)' })).toHaveAttribute('aria-checked', 'false');
    expect(screen.getByRole('checkbox', { name: 'Ліва (L)' })).toHaveAttribute('aria-checked', 'true');
    expect(screen.getByRole('checkbox', { name: 'Білатеральний' })).toHaveAttribute('aria-checked', 'false');
    expect(screen.getByLabelText('Обхват грудей')).toHaveValue('18');
  });

  it('filters the four millimetre fields and reports the right key', () => {
    const onChange = vi.fn();
    render(<MeasurementForms values={{}} onChange={onChange} />);

    const input = screen.getByLabelText('Довжина передпліччя контрлатеральної кінцівки (мм)');
    fireEvent.change(input, { target: { value: '12a,5 мм' } });

    expect(onChange).toHaveBeenCalledWith('contralateral_forearm_length_mm', '12,5');
  });

  it('keeps the top and bottom right views in sync for the same keys', () => {
    render(<Harness />);

    const top = screen.getByLabelText('Ширина передпліччя (схема кукси)');
    const bottom = screen.getByLabelText('Ширина передпліччя');

    fireEvent.change(top, { target: { value: '95' } });
    expect(bottom).toHaveValue('95');

    fireEvent.change(bottom, { target: { value: '100' } });
    expect(top).toHaveValue('100');
  });

  it('disables every field and side checkbox in read-only mode', () => {
    render(
      <MeasurementForms
        values={{
          [UPPER_LIMB_SIDE_KEY]: 'L',
          chest_circumference: '18',
          contralateral_forearm_length_mm: '250',
        }}
        onChange={vi.fn()}
        disabled
      />,
    );

    const diagramInputs = Array.from(document.querySelectorAll<HTMLInputElement>('input.diagram-input'));
    expect(diagramInputs).toHaveLength(22);
    expect(diagramInputs.every((input) => input.disabled)).toBe(true);

    const extra = screen.getByLabelText('Довжина передпліччя контрлатеральної кінцівки (мм)');
    expect(extra).toBeDisabled();
    expect(extra).toHaveValue('250');

    expect(screen.getByRole('checkbox', { name: 'Права (R)' })).toHaveAttribute('aria-disabled', 'true');
    expect(screen.getByRole('checkbox', { name: 'Ліва (L)' })).toHaveAttribute('aria-disabled', 'true');
    expect(screen.getByRole('checkbox', { name: 'Білатеральний' })).toHaveAttribute('aria-disabled', 'true');
  });

  it('counts only the 17 diagram keys', () => {
    const allDiagram = Object.fromEntries(DIAGRAM_KEYS.map((key, index) => [key, String(index + 1)]));

    expect(countFilledMeasurementValues(allDiagram)).toBe(17);
    expect(
      countFilledMeasurementValues({
        ...allDiagram,
        [UPPER_LIMB_SIDE_KEY]: 'R',
        contralateral_forearm_length_mm: '250',
        contralateral_palm_circumference_mm: '210',
        epicondyle_cross_section_mm: '95',
        above_epicondyle_cross_section_mm: '100',
      }),
    ).toBe(17);
    expect(
      countFilledMeasurementValues({
        chest_circumference: '18',
        [UPPER_LIMB_SIDE_KEY]: 'R',
        contralateral_forearm_length_mm: '250',
      }),
    ).toBe(1);
  });
});