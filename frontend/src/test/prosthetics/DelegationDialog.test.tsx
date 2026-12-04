import { beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import DelegationDialog from '@/components/prosthetics/DelegationDialog';

const delegationApiMock = vi.hoisted(() => ({
  eligible: vi.fn(),
  recipients: vi.fn(),
  incoming: vi.fn(),
  outgoing: vi.fn(),
  offer: vi.fn(),
  accept: vi.fn(),
  decline: vi.fn(),
  cancel: vi.fn(),
  transfers: vi.fn(),
}));

const authMock = vi.hoisted(() => ({
  hasPermission: vi.fn(),
}));

vi.mock('@/api/prosthetics', () => ({
  delegationApi: delegationApiMock,
}));

vi.mock('@/services/AuthContext', () => ({
  useAuth: () => authMock,
}));

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}));

const instanceId = '11111111-1111-1111-1111-111111111111';

const eligible = {
  id: instanceId,
  expectedVersion: 3,
  status: 'IN_PROGRESS',
  templateName: 'TP-UL-01',
  currentStageName: 'Гільза',
  currentStepName: 'Негатив',
};

const recipient = { id: 8, fullName: 'Ірина Шевчук', role: 'PROSTHETIST' };

const emptyPage = { content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 };
const emptyEligible = { content: [], page: 0, size: 100, totalElements: 0, totalPages: 0 };

function renderDialog() {
  return render(<DelegationDialog open onOpenChange={() => {}} />);
}

describe('DelegationDialog', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    authMock.hasPermission.mockImplementation((code: string) => code === 'PROSTHETICS_INSTANCE_DELEGATE');
    delegationApiMock.eligible.mockResolvedValue({ data: { ...emptyEligible, content: [eligible] } });
    delegationApiMock.recipients.mockResolvedValue({ data: { ...emptyPage, content: [recipient] } });
    delegationApiMock.incoming.mockResolvedValue({ data: emptyPage });
    delegationApiMock.outgoing.mockResolvedValue({ data: emptyPage });
    delegationApiMock.offer.mockResolvedValue({ data: { requestId: 'r1' } });
    delegationApiMock.accept.mockResolvedValue({ data: { requestId: 'r1', status: 'ACCEPTED' } });
  });

  it('sends a pending request with the selected instance and recipient', async () => {
    renderDialog();

    expect(await screen.findByText('TP-UL-01')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('checkbox'));

    const recipientSelect = await screen.findByLabelText('Отримувач');
    await waitFor(() => expect(recipientSelect.querySelectorAll('option').length).toBeGreaterThan(1));
    fireEvent.change(recipientSelect, { target: { value: '8' } });
    fireEvent.click(screen.getByRole('button', { name: 'Надіслати заявку' }));

    await waitFor(() => expect(delegationApiMock.offer).toHaveBeenCalledTimes(1));
    expect(delegationApiMock.offer).toHaveBeenCalledWith(expect.objectContaining({
      recipientUserId: 8,
      items: [{ instanceId, expectedVersion: 3 }],
      force: false,
    }));
  });

  it('requires a reason in force mode', async () => {
    authMock.hasPermission.mockImplementation((code: string) =>
      code === 'PROSTHETICS_INSTANCE_FORCE_DELEGATE');
    renderDialog();

    expect(await screen.findByText('TP-UL-01')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('checkbox', { name: /Примусово перепризначити/ }));
    await screen.findByText('TP-UL-01', {}, { timeout: 3000 });
    const row = screen.getByText('TP-UL-01').closest('tr');
    expect(row).not.toBeNull();
    fireEvent.click(within(row as HTMLElement).getByRole('checkbox'));
    const recipientSelect = await screen.findByLabelText('Отримувач');
    await waitFor(() => expect(recipientSelect.querySelectorAll('option').length).toBeGreaterThan(1));
    fireEvent.change(recipientSelect, { target: { value: '8' } });

    fireEvent.click(screen.getByRole('button', { name: 'Надіслати заявку' }));
    expect(delegationApiMock.offer).not.toHaveBeenCalled();

    fireEvent.change(screen.getByLabelText('Причина'), { target: { value: 'Потрібна заміна' } });
    fireEvent.click(screen.getByRole('button', { name: 'Надіслати заявку' }));
    await waitFor(() => expect(delegationApiMock.offer).toHaveBeenCalledWith(expect.objectContaining({
      force: true,
      reason: 'Потрібна заміна',
    })));
  });

  it('accepts an incoming request', async () => {
    authMock.hasPermission.mockImplementation((code: string) => code === 'PROSTHETICS_INSTANCE_RECEIVE');
    delegationApiMock.incoming.mockResolvedValue({
      data: {
        ...emptyPage,
        content: [{
          requestId: '22222222-2222-2222-2222-222222222222',
          status: 'PENDING',
          force: false,
          initiatorUserId: 7,
          initiatorName: 'Олег Романюк',
          recipientUserId: 8,
          recipientName: 'Ірина Шевчук',
          itemCount: 1,
          reason: null,
          createdAt: '2026-12-01T10:00:00Z',
          // Relative expiry — the fixture must stay pending whenever the
          // suite runs (a fixed date silently expired the test on 2026-12-04).
          expiresAt: new Date(Date.now() + 24 * 60 * 60 * 1000).toISOString(),
          decidedAt: null,
        }],
      },
    });
    renderDialog();

    fireEvent.click(await screen.findByRole('tab', { name: 'Вхідні' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Прийняти' }));

    await waitFor(() => expect(delegationApiMock.accept).toHaveBeenCalledWith(
      '22222222-2222-2222-2222-222222222222',
    ));
  });

  it('hides decision buttons for an expired pending request', async () => {
    authMock.hasPermission.mockImplementation((code: string) => code === 'PROSTHETICS_INSTANCE_RECEIVE');
    delegationApiMock.incoming.mockResolvedValue({
      data: {
        ...emptyPage,
        content: [{
          requestId: '33333333-3333-3333-3333-333333333333',
          status: 'PENDING',
          force: false,
          initiatorUserId: 7,
          initiatorName: 'Олег Романюк',
          recipientUserId: 8,
          recipientName: 'Ірина Шевчук',
          itemCount: 1,
          reason: null,
          createdAt: '2020-01-01T10:00:00Z',
          expiresAt: '2020-01-04T10:00:00Z',
          decidedAt: null,
        }],
      },
    });
    renderDialog();

    fireEvent.click(await screen.findByRole('tab', { name: 'Вхідні' }));
    expect(await screen.findByText('Термін минув')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Прийняти' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Відхилити' })).not.toBeInTheDocument();
  });
});