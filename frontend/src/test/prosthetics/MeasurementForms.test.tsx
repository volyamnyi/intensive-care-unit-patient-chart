import { useState } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, within } from '@testing-library/react';
import {
  MeasurementForms,
  UPPER_LIMB_BILATERAL_KEY,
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
  'stump_forearm_width',
  'stump_cast_height_at_epicondyle',
  'stump_proximal_forearm_circumference',
  'stump_mid_forearm_circumference',
  'stump_distal_forearm_circumference',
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
  shareStumpValues = false,
}: {
  initialValues?: Record<string, unknown>;
  disabled?: boolean;
  shareStumpValues?: boolean;
}) {
  const [values, setValues] = useState<Record<string, unknown>>(initialValues);
  return (
    <MeasurementForms
      values={values}
      onChange={(key, value) => setValues((prev) => ({ ...prev, [key]: value }))}
      shareStumpValues={shareStumpValues}
      disabled={disabled}
    />
  );
}

describe('MeasurementForms — upper-limb blank (#489)', () => {
  it('renders the side selector, three panels, 22 independent diagram inputs and 4 mm fields', () => {
    render(<MeasurementForms values={{}} onChange={vi.fn()} />);

    expect(screen.getByRole('group', { name: 'Сторона ампутації' })).toBeInTheDocument();
    expect(
      screen.getByRole('combobox', { name: 'Сторона ампутації (R - права; L - ліва)' }),
    ).toBeInTheDocument();
    expect(screen.getByRole('checkbox', { name: 'Білатеральний' })).toBeInTheDocument();

    expect(screen.getByAltText('Схема вимірювання руки: кола обхватів та квадрати довжин')).toBeInTheDocument();
    expect(screen.getByTestId('upper-limb-stump-panel').querySelector('svg')).not.toBeNull();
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

  it('stores the side from the dropdown and the bilateral flag independently', () => {
    const onChange = vi.fn();
    render(<MeasurementForms values={{}} onChange={onChange} />);

    const trigger = screen.getByRole('combobox', {
      name: 'Сторона ампутації (R - права; L - ліва)',
    });
    fireEvent.change(trigger, { target: { value: 'L' } });
    expect(onChange).toHaveBeenCalledWith(UPPER_LIMB_SIDE_KEY, 'L');

    const bilateral = screen.getByRole('checkbox', { name: 'Білатеральний' });
    fireEvent.click(bilateral);
    expect(onChange).toHaveBeenCalledWith(UPPER_LIMB_BILATERAL_KEY, true);
  });

  it('shows the stored side and bilateral flag', () => {
    render(
      <MeasurementForms
        values={{ [UPPER_LIMB_SIDE_KEY]: 'L', [UPPER_LIMB_BILATERAL_KEY]: true }}
        onChange={vi.fn()}
      />,
    );

    expect(
      screen.getByRole('combobox', { name: 'Сторона ампутації (R - права; L - ліва)' }),
    ).toHaveValue('L');
    expect(screen.getByRole('checkbox', { name: 'Білатеральний' })).toHaveAttribute(
      'aria-checked',
      'true',
    );
  });

  it('restores a stored side and tolerates legacy values without new keys', () => {
    render(
      <MeasurementForms
        values={{ [UPPER_LIMB_SIDE_KEY]: 'L', chest_circumference: '18' }}
        onChange={vi.fn()}
      />,
    );

    expect(
      screen.getByRole('combobox', { name: 'Сторона ампутації (R - права; L - ліва)' }),
    ).toHaveValue('L');
    expect(screen.getByRole('checkbox', { name: 'Білатеральний' })).toHaveAttribute(
      'aria-checked',
      'false',
    );
    expect(screen.getByLabelText('Обхват грудей')).toHaveValue('18');
  });

  it('renders a legacy BILATERAL side as the checked bilateral flag', () => {
    render(
      <MeasurementForms
        values={{ [UPPER_LIMB_SIDE_KEY]: 'BILATERAL' }}
        onChange={vi.fn()}
      />,
    );

    expect(screen.getByRole('checkbox', { name: 'Білатеральний' })).toHaveAttribute(
      'aria-checked',
      'true',
    );
    expect(
      screen.getByRole('combobox', { name: 'Сторона ампутації (R - права; L - ліва)' }),
    ).toHaveValue('');
  });

  it('filters the four millimetre fields and reports the right key', () => {
    const onChange = vi.fn();
    render(<MeasurementForms values={{}} onChange={onChange} />);

    const input = screen.getByLabelText('Довжина передпліччя контрлатеральної кінцівки (мм)');
    fireEvent.change(input, { target: { value: '12a,5 мм' } });

    expect(onChange).toHaveBeenCalledWith('contralateral_forearm_length_mm', '12,5');
  });

  it('keeps each TP-UL-02 input independent when typing and clearing', () => {
    render(<Harness />);
    const inputs = screen.getAllByRole('textbox');
    expect(inputs).toHaveLength(26);
    inputs.forEach((input, i) => fireEvent.change(input, { target: { value: String(i + 1) } }));
    inputs.forEach((input, i) => expect(input).toHaveValue(String(i + 1)));
    const top = screen.getByLabelText('Висота гіпсу на надвиростку (схема кукси)');
    const bottom = screen.getByLabelText('Висота гіпсу на надвиростку');
    fireEvent.change(top, { target: { value: '3' } });
    fireEvent.change(bottom, { target: { value: '7' } });
    expect(top).toHaveValue('3');
    fireEvent.change(top, { target: { value: '' } });
    expect(bottom).toHaveValue('7');
  });

  it('keeps legacy values on the lower panel only in TP-UL-02', () => {
    render(<Harness initialValues={{ cast_height_at_epicondyle: '7' }} disabled />);
    expect(screen.getByLabelText('Висота гіпсу на надвиростку')).toHaveValue('7');
    expect(screen.getByLabelText('Висота гіпсу на надвиростку (схема кукси)')).toHaveValue('');
  });

  it('retains the original shared measurements for TP-UL-01', () => {
    render(<Harness shareStumpValues />);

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

    expect(
      screen.getByRole('combobox', { name: 'Сторона ампутації (R - права; L - ліва)' }),
    ).toBeDisabled();
    expect(screen.getByRole('checkbox', { name: 'Білатеральний' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
  });

  it('counts only the 22 diagram keys', () => {
    const allDiagram = Object.fromEntries(DIAGRAM_KEYS.map((key, index) => [key, String(index + 1)]));

    expect(countFilledMeasurementValues(allDiagram)).toBe(22);
    expect(
      countFilledMeasurementValues({
        ...allDiagram,
        [UPPER_LIMB_SIDE_KEY]: 'R',
        contralateral_forearm_length_mm: '250',
        contralateral_palm_circumference_mm: '210',
        epicondyle_cross_section_mm: '95',
        above_epicondyle_cross_section_mm: '100',
      }),
    ).toBe(22);
    expect(
      countFilledMeasurementValues({
        chest_circumference: '18',
        [UPPER_LIMB_SIDE_KEY]: 'R',
        contralateral_forearm_length_mm: '250',
      }),
    ).toBe(1);
  });
});