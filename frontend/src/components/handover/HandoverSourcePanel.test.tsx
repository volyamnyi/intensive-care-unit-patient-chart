import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { HandoverSourcePanel } from './HandoverSourcePanel';
vi.mock('@/api/shiftHandover', () => ({ shiftHandoverApi: {
  source: vi.fn(), attestSource: vi.fn(), acknowledgeSource: vi.fn(),
} }));
it('requires reason, provenance and explicit personal completeness attestation', async () => {
  const handover = { id: 'h1', version: 5, revision: 2, status: 'DRAFT' };
  vi.mocked(shiftHandoverApi.attestSource).mockResolvedValue({ ...handover, version: 6 });
  const onChanged = vi.fn().mockResolvedValue(undefined);
  render(<HandoverSourcePanel handover={handover} allowed={['EDIT']} onChanged={onChanged} />);
  const attest = screen.getByRole('button', { name: 'Зафіксувати ручну атестацію' });
  expect(attest).toBeDisabled();
  fireEvent.change(screen.getByLabelText('Підстава ручного резерву'), { target: { value: 'Джерело недоступне' } });
  fireEvent.change(screen.getByLabelText('Перевірені джерела та межі покриття'), { target: { value: 'Перевірено вручну' } });
  expect(attest).toBeDisabled();
  fireEvent.click(screen.getByLabelText(/Особисто перевірив повноту/));
  fireEvent.click(attest);
  await waitFor(() => expect(onChanged).toHaveBeenCalledOnce());
  expect(shiftHandoverApi.attestSource).toHaveBeenCalledWith('h1', {
    requestKey: expect.any(String), expectedVersion: 5, revision: 2,
  }, 'Джерело недоступне', 'Перевірено вручну');
});
