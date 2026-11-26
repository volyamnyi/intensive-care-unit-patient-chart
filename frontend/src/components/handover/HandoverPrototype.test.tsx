import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { HandoverPrototype } from './HandoverPrototype';

function submit() {
  fireEvent.click(screen.getByRole('button', { name: 'Перевірити готовність (демо)' }));
  fireEvent.click(screen.getByRole('button', { name: 'Підтвердити: зміну здав (демо)' }));
  fireEvent.change(screen.getByLabelText('Демонстраційна роль'), { target: { value: 'incoming' } });
}

describe('handover review prototype', () => {
  it('opening a card does not review it and a filtered-out card still blocks acceptance', () => {
    render(<HandoverPrototype />);
    submit();
    fireEvent.change(screen.getByLabelText('Причина включення'), { target: { value: 'risk' } });
    fireEvent.click(screen.getByRole('button', { name: 'Тестовий пацієнт А' }));
    expect(screen.getByText('Переглянуто 0 із 2 карток')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Позначити як переглянуто (демо)' }));
    fireEvent.click(screen.getByRole('button', { name: 'Повернутися до списку' }));
    expect(screen.getByText('Переглянуто 1 із 2 карток')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Підтвердити: зміну прийняв (демо)' })).toBeDisabled();
    fireEvent.change(screen.getByLabelText('Причина включення'), { target: { value: 'other' } });
    fireEvent.click(screen.getByRole('button', { name: 'Тестовий пацієнт Б' }));
    fireEvent.click(screen.getByRole('button', { name: 'Позначити як переглянуто (демо)' }));
    fireEvent.click(screen.getByRole('button', { name: 'Повернутися до списку' }));
    fireEvent.click(screen.getByRole('checkbox', { name: 'Ризики, питання й наступні завдання обговорено (демо)' }));
    fireEvent.click(screen.getByRole('button', { name: 'Підтвердити: зміну прийняв (демо)' }));
    expect(screen.getByText('Демо: прийнято редакцію 1')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Тестовий пацієнт Б' }));
    expect(screen.getByText('Демонстраційне завдання залишається відкритим після прийняття.')).toBeInTheDocument();
  });

  it('does not expose confirmation buttons to a read-only viewpoint', () => {
    render(<HandoverPrototype />);
    fireEvent.change(screen.getByLabelText('Демонстраційна роль'), { target: { value: 'reader' } });
    expect(screen.queryByRole('button', { name: /Підтвердити:/ })).not.toBeInTheDocument();
    expect(screen.getByRole('note')).toHaveTextContent('Перемикач ролей не є автентифікацією');
  });

  it('reports exact missing fields and invalidates readiness after editing', () => {
    render(<HandoverPrototype />);
    fireEvent.click(screen.getByRole('button', { name: 'Перевірити готовність (демо)' }));
    fireEvent.click(screen.getByRole('button', { name: 'Тестовий пацієнт А' }));
    fireEvent.change(screen.getByLabelText('Поточний стан'), { target: { value: ' ' } });
    fireEvent.click(screen.getByRole('button', { name: 'Повернутися до списку' }));
    expect(screen.getByText('Тестовий пацієнт А: Поточний стан')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Підтвердити: зміну здав (демо)' })).toBeDisabled();
  });

  it('shows full frozen snapshots in the archive regardless of the list filter', () => {
    render(<HandoverPrototype />);
    submit();
    fireEvent.change(screen.getByLabelText('Причина включення'), { target: { value: 'risk' } });
    fireEvent.click(screen.getByRole('button', { name: 'Архів передач' }));
    expect(screen.getByRole('region', { name: 'Архів демонстраційних редакцій' })).toHaveTextContent('Тестовий пацієнт Б');
    expect(screen.getByText('Редакція 1: Передача не завершена (демо)')).toBeInTheDocument();
  });

  it('does not lose card edits after a simulated loading error', () => {
    render(<HandoverPrototype />);
    fireEvent.click(screen.getByRole('button', { name: 'Тестовий пацієнт А' }));
    fireEvent.change(screen.getByLabelText('Поточний стан'), { target: { value: 'Мій локальний текст' } });
    fireEvent.click(screen.getByRole('button', { name: 'Повернутися до списку' }));
    fireEvent.change(screen.getByLabelText('Стан завантаження (симуляція)'), { target: { value: 'error' } });
    expect(screen.getByRole('alert')).toHaveTextContent('Локальний текст не втрачено');
    fireEvent.click(screen.getByRole('button', { name: 'Повторити (демо)' }));
    fireEvent.click(screen.getByRole('button', { name: 'Тестовий пацієнт А' }));
    expect(screen.getByLabelText('Поточний стан')).toHaveValue('Мій локальний текст');
  });

  it('shows the deliberate empty handover instead of confusing it with an empty filter', () => {
    render(<HandoverPrototype scenario="empty" />);
    expect(screen.getByRole('region', { name: 'Порожня передача' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Перевірити готовність (демо)' })).toBeDisabled();
    fireEvent.click(screen.getByLabelText('Суттєвих питань немає (демо)'));
    expect(screen.getByRole('button', { name: 'Перевірити готовність (демо)' })).toBeEnabled();
    expect(screen.getByText('Переглянуто 0 із 0 карток')).toBeInTheDocument();
  });
});
