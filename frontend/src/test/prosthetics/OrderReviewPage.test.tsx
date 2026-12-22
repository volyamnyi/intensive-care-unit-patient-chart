import { describe, it, expect, vi, beforeEach } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import OrderReviewPage from '@/pages/prosthetics/setup/OrderReviewPage';
import type { ProstheticsDraft } from '@/prosthetics/types';

const prostheticsOrderApiMock = vi.hoisted(() => ({
  getById: vi.fn(),
  getDocumentUrl: vi.fn(),
  lowerLimbRepairs: vi.fn(),
}));

const prostheticsPatientApiMock = vi.hoisted(() => ({
  getById: vi.fn(),
}));

const flowTemplateApiMock = vi.hoisted(() => ({
  list: vi.fn(),
}));

const flowInstanceApiMock = vi.hoisted(() => ({
  list: vi.fn(),
  create: vi.fn(),
}));

vi.mock('@/api/prosthetics', () => ({
  prostheticsOrderApi: prostheticsOrderApiMock,
  prostheticsPatientApi: prostheticsPatientApiMock,
  flowTemplateApi: flowTemplateApiMock,
  flowInstanceApi: flowInstanceApiMock,
}));

const useProsthetics = vi.hoisted(() => vi.fn());
const resetDraftMock = vi.hoisted(() => vi.fn());
const navigateMock = vi.hoisted(() => vi.fn());

vi.mock('@/prosthetics/ProstheticsContext', () => ({
  useProsthetics,
}));

vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual<typeof import('react-router-dom')>('react-router-dom');
  return {
    ...actual,
    useNavigate: () => navigateMock,
  };
});

function mockUseProsthetics(draft: ProstheticsDraft = { patientId: null, orderId: null, templateId: null, instanceId: null }) {
  useProsthetics.mockReturnValue({
    draft,
    setDraftField: vi.fn(),
    resetDraft: resetDraftMock,
  });
}

const orderMock = { id: 'o1', orderNumber: 'ORD-001', patientId: 'p1', productType: 'Протез', amputationLevel: 'above', limbSide: 'left', status: 'ACTIVE', createdAt: '2026-01-01T00:00:00Z' };
const documentUrlMock = 'https://mis.example/document?request=abc';
const templateMock = {
  id: 't1',
  name: 'TP-UL-01',
  description: 'Операційна карта',
  productType: 'Протез',
  amputationLevel: 'above',
  limbSide: 'left',
  status: 'ACTIVE',
  templateVersion: 1,
  estimatedDurationMin: 480,
  stages: [],
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
};

describe('OrderReviewPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    prostheticsOrderApiMock.getById.mockResolvedValue({ data: orderMock });
    prostheticsOrderApiMock.getDocumentUrl.mockResolvedValue({
      data: { documentId: 1, documentTemplateName: 'Замовлення на протез', documentUrl: documentUrlMock },
    });
    prostheticsPatientApiMock.getById.mockResolvedValue({
      data: { id: 'p1', pib: 'Іван Іванов', birthDate: '1980-01-01' },
    });
    flowTemplateApiMock.list.mockResolvedValue({ data: [templateMock] });
    flowInstanceApiMock.list.mockResolvedValue({ data: [] });
  });

  const repairTitle = 'Замовлення на ремонт нижніх кінцівок';

  async function review(productType: string) {
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    prostheticsOrderApiMock.getById.mockResolvedValueOnce({ data: { ...orderMock, productType } });
    render(<MemoryRouter><OrderReviewPage /></MemoryRouter>);
    await screen.findByTitle('Замовлення на протез (MIS)');
  }

  it('only loads repairs when the lower-limb tab opens and switches between documents', async () => {
    prostheticsOrderApiMock.lowerLimbRepairs.mockResolvedValue({ data: [
      { orderNumber: 'R1', documentUrl: 'https://mis.example/1' },
      { orderNumber: 'R2', documentUrl: 'https://mis.example/2' },
    ] });
    await review('LOWER_LIMB');
    expect(prostheticsOrderApiMock.lowerLimbRepairs).not.toHaveBeenCalled();
    const tab = screen.getByRole('tab', { name: repairTitle });
    expect(screen.getByRole('tab', { name: 'Замовлення на протез' }).nextElementSibling).toBe(tab);
    fireEvent.click(tab);
    const frame = await screen.findByTitle(`${repairTitle} (MIS)`);
    expect(frame).toHaveAttribute('src', 'https://mis.example/1');
    fireEvent.change(screen.getByRole('combobox', { name: 'Замовлення на ремонт пацієнта' }), { target: { value: '1' } });
    expect(frame).toHaveAttribute('src', 'https://mis.example/2');
    fireEvent.click(screen.getByRole('tab', { name: 'Замовлення на протез' }));
    expect(await screen.findByTitle('Замовлення на протез (MIS)')).toHaveAttribute('src', documentUrlMock);
  });

  it('hides repairs for upper limbs', async () => {
    await review('UPPER_LIMB');
    expect(screen.queryByRole('tab', { name: repairTitle })).toBeNull();
    expect(prostheticsOrderApiMock.lowerLimbRepairs).not.toHaveBeenCalled();
  });

  it('allows retry and shows an empty result', async () => {
    prostheticsOrderApiMock.lowerLimbRepairs.mockRejectedValueOnce(new Error()).mockResolvedValueOnce({ data: [] });
    await review('LOWER_LIMB');
    fireEvent.click(screen.getByRole('tab', { name: repairTitle }));
    fireEvent.click(await screen.findByText('Спробувати ще раз'));
    expect(await screen.findByText(/немає доступних замовлень на ремонт/)).toBeInTheDocument();
  });

  it('opens a repair order picked on step 2 directly in the repair tab', async () => {
    const repairUrl = 'https://mis.example/document?request=repair';
    mockUseProsthetics({
      patientId: 'p1', orderId: null, templateId: null, instanceId: null,
      misDocumentUrl: repairUrl, misDocumentId: '816937',
      misDocumentTemplateName: 'Замовлення на ремонт ( нижні кінцівки )',
      misDocumentTemplateId: '346',
    });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    await waitFor(() => {
      const frame = screen.getByTitle(`${repairTitle} (MIS)`);
      expect(frame.getAttribute('src')).toBe(repairUrl);
    });
    expect(screen.getByText(/MIS: Замовлення на ремонт/)).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: repairTitle })).toHaveAttribute('aria-selected', 'true');
    expect(screen.queryByRole('tab', { name: 'Замовлення на протез' })).toBeNull();
    expect(screen.queryByRole('tab', { name: 'Матеріали' })).toBeNull();
    expect(prostheticsOrderApiMock.lowerLimbRepairs).not.toHaveBeenCalled();
    expect(prostheticsOrderApiMock.getById).not.toHaveBeenCalled();
    expect(screen.queryByRole('button', { name: /Старт/i })).not.toBeInTheDocument();
    expect(screen.getByText(/Замовлення на ремонт доступне для перегляду/)).toBeInTheDocument();
  });

  it('renders the page title in redirect state', () => {
    mockUseProsthetics({ patientId: null, orderId: null, templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    expect(screen.getByText('Перевірка замовлення')).toBeInTheDocument();
  });

  it('shows loading state initially', async () => {
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    expect(screen.getByText(/Завантаження даних/)).toBeInTheDocument();
    expect(await screen.findByRole('tab', { name: 'Деталі' })).toBeVisible();
  });

  it('redirects when orderId is missing', () => {
    mockUseProsthetics({ patientId: null, orderId: null, templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    expect(screen.getByText(/Необхідно обрати замовлення/)).toBeInTheDocument();
  });

  it('renders order details after load', async () => {
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    await waitFor(() => {
      expect(screen.getByRole('tab', { name: 'Деталі' })).toBeInTheDocument();
    });
    fireEvent.click(screen.getByRole('tab', { name: 'Деталі' }));
    await waitFor(() => {
      expect(screen.getByText(/Замовлення #ORD-001/)).toBeInTheDocument();
    });
  });

  it('shows error state on fetch failure', async () => {
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    prostheticsOrderApiMock.getById.mockRejectedValue(new Error('network'));
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    await waitFor(() => {
      expect(screen.getByText(/Не вдалося завантажити дані/)).toBeInTheDocument();
    });
  });

  it('has three tabs: details, document, materials', async () => {
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    await waitFor(() => expect(screen.getByRole('tab', { name: 'Деталі' })).toBeInTheDocument());
    fireEvent.click(screen.getByRole('tab', { name: 'Деталі' }));
    await waitFor(() => expect(screen.getByText(/Замовлення #ORD-001/)).toBeInTheDocument());
    expect(screen.getByRole('tab', { name: 'Деталі' })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: 'Замовлення на протез' })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: 'Матеріали' })).toBeInTheDocument();
  });

  it('renders patient full name from fetched data', async () => {
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    await waitFor(() => expect(screen.getByRole('tab', { name: 'Деталі' })).toBeInTheDocument());
    fireEvent.click(screen.getByRole('tab', { name: 'Деталі' }));
    await waitFor(() => {
      expect(screen.getByText('Іван Іванов')).toBeInTheDocument();
    });
  });

  it('renders the MIS-hosted document URL in an iframe', async () => {
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    await waitFor(() => {
      const frame = screen.getByTitle('Замовлення на протез (MIS)');
      expect(frame).toBeInTheDocument();
      expect(frame.getAttribute('src')).toBe(documentUrlMock);
    });
    const link = screen.getByRole('link', { name: /Відкрити замовлення на протез у MIS/ });
    expect(link).toHaveAttribute('href', documentUrlMock);
  });

  it('disables start button until document is loaded', async () => {
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    await waitFor(() => {
      expect(screen.getByTitle('Замовлення на протез (MIS)')).toBeInTheDocument();
    });
  });

  it('auto-selects a sole exact template and creates the process from review', async () => {
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    flowInstanceApiMock.create.mockResolvedValue({ data: { id: 'instance-1' } });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    await waitFor(() => expect(screen.getByRole('tab', { name: 'Деталі' })).toBeInTheDocument());
    const startButton = screen.getByRole('button', { name: /Старт/i });
    expect(startButton).not.toBeDisabled();
    fireEvent.click(startButton);
    await waitFor(() => {
      expect(flowInstanceApiMock.list).toHaveBeenCalled();
    });
    await waitFor(() => {
      expect(flowInstanceApiMock.create).toHaveBeenCalledWith({
        orderId: 'o1',
        templateId: 't1',
      });
      expect(navigateMock).toHaveBeenCalledWith('/prosthetics/process/instance-1');
    });
    // Regression (#454, caught live by the E2E pause test): clearing the draft
    // before navigating re-runs the guard effect, bounces to step 2 and leaves
    // the just-created process unreachable.
    expect(resetDraftMock).not.toHaveBeenCalled();
  });

  it('requires an explicit selection when several exact templates match', async () => {
    flowTemplateApiMock.list.mockResolvedValue({
      data: [templateMock, { ...templateMock, id: 't2', name: 'TP-UL-02' }],
    });
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );

    await waitFor(() => expect(screen.getByRole('radio', { name: /TP-UL-01/ })).toBeInTheDocument());
    expect(screen.getByRole('button', { name: /Оберіть маршрут/ })).toBeDisabled();
    fireEvent.click(screen.getByRole('radio', { name: /TP-UL-02/ }));
    expect(screen.getByRole('button', { name: 'Старт' })).toBeEnabled();
  });

  it('offers product-type fallback only for manual selection', async () => {
    flowTemplateApiMock.list
      .mockResolvedValueOnce({ data: [] })
      .mockResolvedValueOnce({ data: [templateMock] });
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );

    await waitFor(() =>
      expect(screen.getByText(/Точного збігу за рівнем ампутації немає/)).toBeInTheDocument(),
    );
    expect(screen.getByRole('radio', { name: /TP-UL-01/ })).not.toBeChecked();
    expect(screen.getByRole('button', { name: /Оберіть маршрут/ })).toBeDisabled();
  });

  it('blocks process creation when there are no compatible templates', async () => {
    flowTemplateApiMock.list.mockResolvedValue({ data: [] });
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );

    await waitFor(() =>
      expect(screen.getByText(/Для цього замовлення немає активного шаблону/)).toBeInTheDocument(),
    );
    expect(screen.getByRole('button', { name: /Немає доступних маршрутів/ })).toBeDisabled();
    expect(flowInstanceApiMock.create).not.toHaveBeenCalled();
  });

  it('prefers the draft MIS document without resolving through the local order', async () => {
    mockUseProsthetics({
      patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null,
      misDocumentUrl: documentUrlMock, misDocumentId: '681078',
      misDocumentTemplateName: 'Замовлення на протези нижніх кінцівок',
    });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    await waitFor(() => {
      const frame = screen.getByTitle('Замовлення на протез (MIS)');
      expect(frame.getAttribute('src')).toBe(documentUrlMock);
    });
    expect(prostheticsOrderApiMock.getDocumentUrl).not.toHaveBeenCalled();
    expect(screen.getByText(/MIS: Замовлення на протези нижніх кінцівок/)).toBeInTheDocument();
  });

  it('renders the MIS document without a local order and hides Start', async () => {
    mockUseProsthetics({
      patientId: 'p1', orderId: null, templateId: null, instanceId: null,
      misDocumentUrl: documentUrlMock, misDocumentId: '681078',
      misDocumentTemplateName: 'Замовлення на протези нижніх кінцівок',
    });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    await waitFor(() => {
      const frame = screen.getByTitle('Замовлення на протез (MIS)');
      expect(frame.getAttribute('src')).toBe(documentUrlMock);
    });
    expect(prostheticsOrderApiMock.getById).not.toHaveBeenCalled();
    expect(screen.queryByRole('button', { name: /Старт/i })).not.toBeInTheDocument();
    expect(screen.getByText(/Для старту процесу оберіть локальне замовлення/)).toBeInTheDocument();
  });

  it('blocks start when an active process already exists', async () => {
    flowInstanceApiMock.list.mockResolvedValue({
      data: [{ id: 'i1', orderId: 'o1', status: 'IN_PROGRESS' }],
    });
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    await waitFor(() => expect(screen.getByRole('tab', { name: 'Деталі' })).toBeInTheDocument());
    const startButton = screen.getByRole('button', { name: /Старт/i });
    fireEvent.click(startButton);
    await waitFor(() => {
      expect(
        screen.getByText(/Для цього замовлення вже існує процес у роботі/),
      ).toBeInTheDocument();
    });
    expect(navigateMock).not.toHaveBeenCalled();
  });

  it('shows a create failure and stays on review when the backend fails unexpectedly', async () => {
    flowInstanceApiMock.create.mockRejectedValue({ response: { status: 500 } });
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    await waitFor(() => expect(screen.getByRole('button', { name: /Старт/i })).toBeEnabled());
    fireEvent.click(screen.getByRole('button', { name: /Старт/i }));
    await waitFor(() => {
      expect(screen.getByText('Не вдалося створити процес')).toBeInTheDocument();
    });
    expect(flowInstanceApiMock.create).toHaveBeenCalledWith({ orderId: 'o1', templateId: 't1' });
    expect(navigateMock).not.toHaveBeenCalled();
  });

  it('surfaces the backend message when creation is rejected as a duplicate', async () => {
    flowInstanceApiMock.create.mockRejectedValue({
      response: { status: 409, data: { message: 'Процес для цього замовлення вже існує' } },
    });
    mockUseProsthetics({ patientId: 'p1', orderId: 'o1', templateId: null, instanceId: null });
    render(
      <MemoryRouter initialEntries={['/prosthetics/new/review-order']}>
        <OrderReviewPage />
      </MemoryRouter>,
    );
    await waitFor(() => expect(screen.getByRole('button', { name: /Старт/i })).toBeEnabled());
    fireEvent.click(screen.getByRole('button', { name: /Старт/i }));
    await waitFor(() => {
      expect(screen.getByText('Процес для цього замовлення вже існує')).toBeInTheDocument();
    });
    expect(navigateMock).not.toHaveBeenCalled();
  });
});
