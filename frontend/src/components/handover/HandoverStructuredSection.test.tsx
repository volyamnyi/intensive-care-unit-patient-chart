import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { expect, it, vi } from 'vitest';
import type { ConsultationRecord, ProcedureRecord, UnscheduledOrderRecord } from '@/api/shiftHandover';
import { HandoverStructuredSection } from './HandoverStructuredSection';

type Section = 'unscheduled' | 'consultations' | 'procedures';

function Harness({ section, onChange }: { section: Section; onChange: (value: string) => void }) {
  const [value, setValue] = useState<string | undefined>(undefined);
  return <HandoverStructuredSection section={section} value={value} disabled={false}
    onChange={next => { setValue(next); onChange(next); }} />;
}

it('adds and serializes a structured unscheduled order instead of one free-text field', async () => {
  const onChange = vi.fn();
  render(<Harness section="unscheduled" onChange={onChange} />);
  await userEvent.click(screen.getByRole('button', { name: 'Додати позапланове призначення' }));
  fireEvent.change(screen.getByLabelText('Що призначено'), { target: { value: 'Синтетичний препарат' } });
  fireEvent.change(screen.getByLabelText('Причина'), { target: { value: 'Синтетична причина' } });
  fireEvent.change(screen.getByLabelText('Час призначення'), { target: { value: '2026-11-28T10:00' } });
  fireEvent.change(screen.getByLabelText('Подальший контроль'), { target: { value: 'Контроль ефекту' } });
  fireEvent.change(screen.getByLabelText('Хто контролює'), { target: { value: 'Лікар' } });
  await waitFor(() => {
    const last = onChange.mock.calls.at(-1)?.[0] as string;
    expect(JSON.parse(last) as UnscheduledOrderRecord[]).toEqual([expect.objectContaining({
      order: 'Синтетичний препарат', reason: 'Синтетична причина',
      prescribedAt: '2026-11-28T10:00', followUp: 'Контроль ефекту', owner: 'Лікар',
    })]);
  });
});

it('keeps consultation urgency, result status and next-shift action structured', async () => {
  const onChange = vi.fn();
  render(<Harness section="consultations" onChange={onChange} />);
  await userEvent.click(screen.getByRole('button', { name: 'Додати консультацію або обстеження' }));
  fireEvent.change(screen.getByLabelText('Ургентність'), { target: { value: 'URGENT' } });
  fireEvent.change(screen.getByLabelText('Час запиту'), { target: { value: '2026-11-28T10:00' } });
  fireEvent.change(screen.getByLabelText('Що потрібно наступній зміні'), { target: { value: 'Перевірити результат' } });
  fireEvent.change(screen.getByLabelText('Відповідальний'), { target: { value: 'Лікар' } });
  await waitFor(() => {
    const last = onChange.mock.calls.at(-1)?.[0] as string;
    expect((JSON.parse(last) as ConsultationRecord[])[0]).toEqual(expect.objectContaining({
      urgency: 'URGENT', requestedAt: '2026-11-28T10:00',
      nextAction: 'Перевірити результат', responsible: 'Лікар',
    }));
  });
});

it('keeps procedure type, next review and responsible structured', async () => {
  const onChange = vi.fn();
  render(<Harness section="procedures" onChange={onChange} />);
  await userEvent.click(screen.getByRole('button', { name: 'Додати процедуру або перев’язку' }));
  fireEvent.change(screen.getByLabelText('Тип'), { target: { value: 'DRESSING' } });
  fireEvent.change(screen.getByLabelText('Час виконання (якщо виконано)'), { target: { value: '2026-11-28T11:00' } });
  fireEvent.change(screen.getByLabelText('Результат'), { target: { value: 'Пов’язка виконана' } });
  fireEvent.change(screen.getByLabelText('Наступний огляд'), { target: { value: '2026-11-29T09:00' } });
  fireEvent.change(screen.getByLabelText('Відповідальний'), { target: { value: 'Медична сестра' } });
  await waitFor(() => {
    const last = onChange.mock.calls.at(-1)?.[0] as string;
    expect((JSON.parse(last) as ProcedureRecord[])[0]).toEqual(expect.objectContaining({
      type: 'DRESSING', performedAt: '2026-11-28T11:00', result: 'Пов’язка виконана',
      nextReviewAt: '2026-11-29T09:00', responsible: 'Медична сестра',
    }));
  });
});