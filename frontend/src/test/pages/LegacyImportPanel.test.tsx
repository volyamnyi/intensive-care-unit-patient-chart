import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import LegacyImportPanel from '../../pages/admin/LegacyImportPanel';
import client from '../../api/client';

vi.mock('../../api/client', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
const endpoint = '/admin/legacy-prescriptions';
const plan = { sheets: 1, skipped: 0, rows: { prescription_items: 3 }, token: 'a'.repeat(64) };
const preview = () => screen.getByRole('button', { name: 'Попередній перегляд' });
const apply = () => screen.getByRole('button', { name: 'Імпортувати' });
const confirm = () => screen.getByRole('button', { name: 'Підтвердити імпорт' });

describe('LegacyImportPanel', () => {
  beforeEach(() => {
    vi.resetAllMocks();
    vi.mocked(client.get).mockResolvedValue({ data: [] });
    vi.mocked(client.post).mockResolvedValueOnce({ data: plan });
  });

  it('requires a preview and explicit confirmation and refreshes the journal', async () => {
    const user = userEvent.setup();
    vi.mocked(client.post).mockResolvedValueOnce({ data: { ...plan, token: null } });
    render(<LegacyImportPanel />);
    expect(preview()).toBeDisabled();
    await user.type(screen.getByLabelText('ID листка у старій версії'), '123');
    await user.click(preview());
    expect(client.post).toHaveBeenCalledWith(endpoint + '/preview', { background: true, scope: 'sheet=123' });
    await user.click(apply());
    await user.click(screen.getByRole('button', { name: 'Скасувати' }));
    expect(client.post).toHaveBeenCalledTimes(1);
    await user.click(apply());
    await user.click(confirm());
    expect(client.post).toHaveBeenLastCalledWith(endpoint + '/apply', { background: true, scope: 'sheet=123', token: plan.token });
    expect(await screen.findByText('Результат імпорту')).toBeInTheDocument();
    await waitFor(() => expect(client.get).toHaveBeenCalledTimes(2));
  });

  it('reads background results without submitting the import twice', async () => {
    const user = userEvent.setup();
    vi.mocked(client.post).mockReset().mockResolvedValueOnce({ data: { jobId: 'preview' } })
      .mockResolvedValueOnce({ data: { jobId: 'apply' } });
    vi.mocked(client.get).mockResolvedValueOnce({ data: [] }).mockResolvedValueOnce({ data: plan })
      .mockResolvedValueOnce({ data: { ...plan, token: null } });
    render(<LegacyImportPanel />);
    await user.click(screen.getByLabelText('Усі листки'));
    await user.click(preview());
    await user.click(await screen.findByRole('button', { name: 'Імпортувати' }));
    await user.click(confirm());
    expect(await screen.findByText('Результат імпорту')).toBeInTheDocument();
    expect(client.get).toHaveBeenCalledWith(endpoint + '/jobs/apply', expect.anything());
    expect(client.post).toHaveBeenCalledTimes(2);
  });

  it('resumes the status of a running import after a reload without another POST', async () => {
    sessionStorage.setItem('legacy-import-active-job', 'running');
    vi.mocked(client.get).mockResolvedValueOnce({ data: [] })
       .mockResolvedValueOnce({ data: { jobId: 'running', progress: { stage: 'IMPORTING', processed: 1, total: 4 } } });
    const view = render(<LegacyImportPanel />);
    expect(await screen.findByText(/Імпорт триває/)).toBeInTheDocument();
    expect(preview()).toBeDisabled();
    expect(await screen.findByText('1 із 4')).toBeInTheDocument();
    expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '25');
    view.unmount();
    vi.mocked(client.get).mockResolvedValueOnce({ data: [] })
      .mockResolvedValueOnce({ data: { ...plan, token: null } });
    render(<LegacyImportPanel />);
    expect(await screen.findByText('Результат імпорту')).toBeInTheDocument();
    expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '100');
    expect(sessionStorage.getItem('legacy-import-active-job')).toBeNull();
    expect(client.post).not.toHaveBeenCalled();
  });

  it('reserves 100% for a successful commit', async () => {
    sessionStorage.setItem('legacy-import-active-job', 'saving');
    vi.mocked(client.get).mockResolvedValueOnce({ data: [] }).mockResolvedValueOnce({
      data: { jobId: 'saving', progress: { stage: 'COMMITTING', processed: 8, total: 8 } },
    });
    render(<LegacyImportPanel />);
    expect(await screen.findByText('8 із 8')).toBeInTheDocument();
    expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '99');
    expect(screen.getByText(/Зберігаємо зміни/)).toBeInTheDocument();
    sessionStorage.removeItem('legacy-import-active-job');
  });

  it('discards the token after edits and does not offer to import duplicates', async () => {
    const user = userEvent.setup();
    vi.mocked(client.post).mockResolvedValueOnce({ data: { ...plan, sheets: 0, skipped: 1, token: null } });
    render(<LegacyImportPanel />);
    await user.click(screen.getByLabelText('За пацієнтом'));
    const input = screen.getByLabelText('ID пацієнта в МІС');
    await user.type(input, '9');
    await user.click(preview());
    expect(client.post).toHaveBeenCalledWith(endpoint + '/preview', { background: true, scope: 'patient=9' });
    expect(apply()).toBeEnabled();
    await user.type(input, '1');
    expect(screen.queryByText('Імпортувати')).toBeNull();
    await user.click(screen.getByLabelText('Усі листки'));
    await user.click(preview());
    expect(client.post).toHaveBeenLastCalledWith(endpoint + '/preview', { background: true, scope: 'all' });
    expect(await screen.findByText('Усі вибрані листки вже перенесено.')).toBeInTheDocument();
  });

  it('shows status changes before applying a patient import', async () => {
    const user = userEvent.setup();
    vi.mocked(client.post).mockReset().mockResolvedValueOnce({ data: { ...plan, rows: { archived_open_sheets: 1, archive_details: 1, changed_sheets: 1, protected_sheets: 1, unlinked: 1 } } });
    render(<LegacyImportPanel />);
    await user.click(screen.getByLabelText('За пацієнтом'));
    await user.type(screen.getByLabelText(/ID пацієнта/), '7');
    await user.click(preview());
    expect(await screen.findByText(/Оновлення зі збереженням ID — 1/)).toBeInTheDocument();
    expect(screen.getByText(/Пропущено через локальні зміни/)).toBeInTheDocument();
    expect(screen.getByText(/неоднозначний зв’язок у джерелі — 1/)).toBeInTheDocument();
    expect(await screen.findByText(/Листків з окремими даними лише в архіві — 1/)).toBeInTheDocument();
    expect(await screen.findByText(/Відкритих листків буде перенесено як закриті — 1/)).toBeInTheDocument();
    await user.click(apply());
    expect(await screen.findByText(/З них відкритих листків буде перенесено як закриті — 1/)).toBeInTheDocument();
  });

  it('reports pending routes without blocking confirmation', async () => {
    const user = userEvent.setup();
    vi.mocked(client.post).mockReset().mockResolvedValueOnce({ data: { ...plan, rows: { pending_routes: 2 } } });
    render(<LegacyImportPanel />);
    await user.click(screen.getByLabelText('Усі листки'));
    await user.click(preview());
    expect(await screen.findByText(/Потребують уточнення способу введення — 2/)).toBeInTheDocument();
    expect(apply()).toBeEnabled();
  });

  it('blocks replay after a conflict', async () => {
    const user = userEvent.setup();
    vi.mocked(client.post).mockRejectedValueOnce({ response: { data: { message: 'Дані змінилися.' } } });
    render(<LegacyImportPanel />);
    await user.click(screen.getByLabelText('Усі листки'));
    await user.click(preview());
    await user.click(apply());
    await user.click(confirm());
    expect(await screen.findByRole('alert')).toHaveTextContent('Дані змінилися.');
    expect(screen.queryByText('Імпортувати')).toBeNull();
  });
});
