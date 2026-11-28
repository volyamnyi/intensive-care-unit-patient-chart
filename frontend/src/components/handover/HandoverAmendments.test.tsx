import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { shiftHandoverApi, type HandoverAmendment } from '@/api/shiftHandover';
import { HandoverAmendments } from './HandoverAmendments';
vi.mock('@/api/shiftHandover', () => ({ shiftHandoverApi: { amendmentAction: vi.fn(), createAmendment: vi.fn() } }));
it('requires explicit personal reading before acknowledgement', async () => {
  const amendment: HandoverAmendment = { id: 'a1', handoverId: 'h1', originalRevision: 2, version: 4, status: 'SUBMITTED',
    authorId: 1, authorRole: 'DOCTOR', responsibleDoctorId: 2, reason: 'Correction', content: 'Synthetic correction',
    createdAt: '', submittedAt: '', acknowledgedBy: null, acknowledgedRole: null, acknowledgedAt: null };
  vi.mocked(shiftHandoverApi.amendmentAction).mockResolvedValue({ id: 'a1', version: 5, status: 'ACKNOWLEDGED' });
  render(<HandoverAmendments handover={{ id: 'h1', version: 7, revision: 2, status: 'COMPLETED' }}
    amendments={[amendment]} allowed={['AMEND_ACK']} onChanged={vi.fn().mockResolvedValue(undefined)} />);
  const button = screen.getByRole('button', { name: 'Підтвердити ознайомлення з доповненням' });
  expect(button).toBeDisabled();
  fireEvent.click(screen.getByLabelText('Особисто прочитав доповнення a1'));
  fireEvent.click(button);
  await waitFor(() => expect(shiftHandoverApi.amendmentAction).toHaveBeenCalledWith('h1', amendment, 'acknowledge', expect.any(String)));
});
