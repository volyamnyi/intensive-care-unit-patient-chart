import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { MemoryRouter, Routes, Route } from 'react-router-dom';
import WizardScreen from '@/pages/prosthetics/process/WizardScreen';
import type { FlowInstance, SnapshotTemplate } from '@/prosthetics/types';

vi.mock('@/services/AuthContext', () => ({
  useAuth: () => ({
    user: { fullName: 'Test User', role: 'PROSTHETIST' },
    selectApp: vi.fn(),
    hasRole: vi.fn(() => false),
    isAuthenticated: true,
    loading: false,
  }),
}));

const flowInstanceApiMock = vi.hoisted(() => ({
  getById: vi.fn(),
  getSnapshot: vi.fn(),
  start: vi.fn(),
  completeStep: vi.fn(),
  backward: vi.fn(),
  listExecutions: vi.fn(),
  pause: vi.fn(),
  resume: vi.fn(),
  uploadEvidence: vi.fn(),
  listEvidence: vi.fn().mockResolvedValue({ data: [] }),
  deleteEvidence: vi.fn().mockResolvedValue({}),
  patchStepNote: vi.fn().mockResolvedValue({ data: {} }),
  list: vi.fn(),
  create: vi.fn(),
  fail: vi.fn(),
  downloadEvidence: vi.fn(),
  generateReport: vi.fn(),
  brak: vi.fn(),
  getBrakEvents: vi.fn(),
  getBranches: vi.fn(),
}));

const prostheticsOrderApiMock = vi.hoisted(() => ({ getById: vi.fn() }));
const prostheticsPatientApiMock = vi.hoisted(() => ({ getById: vi.fn() }));

vi.mock('@/api/prosthetics', () => ({
  flowInstanceApi: flowInstanceApiMock,
  prostheticsOrderApi: prostheticsOrderApiMock,
  prostheticsPatientApi: prostheticsPatientApiMock,
}));

const inProgressInstance = (overrides: Partial<FlowInstance> = {}): FlowInstance => ({
  id: 'inst-1',
  templateId: 'tpl-1',
  patientId: 'pat-1',
  orderId: 'ord-1',
  assignedUserId: 5,
  status: 'IN_PROGRESS',
  currentStageId: 'stage-1',
  currentStepId: 'step-1',
  currentExecutionId: 'exec-1',
  templateName: 'TP-UL-01',
  patientPib: 'Сніжко Іван Петрович',
  orderNumber: 'ПВ-26-0413',
  currentStageName: 'Термоформування',
  currentStepName: 'Термоформування тестової гільзи',
  startTime: '2026-01-01T08:00:00Z',
  endTime: null,
  totalActiveSeconds: 120,
  totalIdleSeconds: 0,
  failReason: null,
  pausedAt: null,
  resumedAt: null,
  pauseCategory: null,
  createdAt: '2026-01-01T08:00:00Z',
  updatedAt: '2026-01-01T08:00:00Z',
  ...overrides,
});

const snapshotWith = (step: SnapshotTemplate['stages'][number]['steps'][number]): SnapshotTemplate => ({
  name: 'Протез передпліччя',
  version: 1,
  productType: 'UPPER_LIMB',
  amputationLevel: 'Передпліччя',
  limbSide: 'Ліва',
  estimatedDurationMin: 300,
  stages: [
    {
      id: 'stage-1',
      name: 'Термоформування',
      stageType: 'TECHNICAL',
      canSkip: false,
      requiresApproval: false,
      steps: [step],
    },
  ],
});

const ppeStep = {
  id: 'e0000041-0000-0000-0000-000000000001',
  name: 'Вакуумне термоформування тестової гільзи',
  stepType: 'INFORMATION',
  mandatory: true,
  allowBackward: true,
  autoStartTimer: true,
  normDurationMin: 15,
  elements: [
    {
      id: 'f0000044-0000-0000-0000-000000000001',
      elementType: 'CHECKBOX',
      label: 'Засоби індивідуального захисту: захисні окуляри',
      required: true,
      unit: null,
      minValue: null,
      maxValue: null,
      minCount: null,
      maxCount: null,
      regexPattern: null,
      options: null,
      mimeTypes: null,
      maxSizeMb: null,
    },
    {
      id: 'f0000042-0000-0000-0000-000000000001',
      elementType: 'CHECKBOX',
      label: 'Гільза сформована',
      required: true,
      unit: null,
      minValue: null,
      maxValue: null,
      minCount: null,
      maxCount: null,
      regexPattern: null,
      options: null,
      mimeTypes: null,
      maxSizeMb: null,
    },
  ],
};

function renderWizard() {
  return render(
    <MemoryRouter initialEntries={['/prosthetics/process/inst-1/wizard']}>
      <Routes>
        <Route path="/prosthetics/process/:id/wizard" element={<WizardScreen />} />
        <Route path="/prosthetics/process/:id" element={<div>Process Layout</div>} />
        <Route path="/prosthetics/process/:id/done" element={<div>Done Page</div>} />
        <Route path="/prosthetics/process/:id/failed" element={<div>Failed Page</div>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('WizardScreen — standalone PPE screen (upper limb)', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    flowInstanceApiMock.getById.mockResolvedValue({
      data: inProgressInstance({
        currentStepId: ppeStep.id,
        currentStepName: ppeStep.name,
      }),
    });
    flowInstanceApiMock.getSnapshot.mockResolvedValue({ data: snapshotWith(ppeStep) });
    flowInstanceApiMock.start.mockResolvedValue({ data: inProgressInstance() });
    flowInstanceApiMock.listExecutions.mockResolvedValue({ data: [] });
    flowInstanceApiMock.completeStep.mockResolvedValue({ data: inProgressInstance() });
    prostheticsOrderApiMock.getById.mockResolvedValue({
      data: { id: 'ord-1', orderNumber: 'ПВ-26-0413', patientId: 'pat-1' },
    });
    prostheticsPatientApiMock.getById.mockResolvedValue({
      data: { id: 'pat-1', pib: 'Сніжко Іван Петрович' },
    });
  });

  it.each([
    ['Обробка тестової гільзи', 'e0000121-0000-0000-0000-000000000121'],
    ['Обробка постійної внутрішньої гільзи', 'e0000122-0000-0000-0000-000000000122'],
  ])('omits the TP-UL-02 list for %s but keeps the photo and confirmation', async (name, id) => {
    const step = {
      ...ppeStep,
      id,
      name,
      stepType: 'CHECKLIST',
      elements: ['захисні окуляри', 'респіратор', 'захисні навушники'].map((label, index) => ({
        ...ppeStep.elements[0],
        id: 'ppe-' + index,
        label: 'Засоби індивідуального захисту: ' + label,
      })),
    };
    flowInstanceApiMock.getById.mockResolvedValue({
      data: inProgressInstance({ templateName: 'TP-UL-02', currentStepId: step.id, currentStepName: step.name }),
    });
    flowInstanceApiMock.getSnapshot.mockResolvedValue({ data: { ...snapshotWith(step), name: 'TP-UL-02' } });
    renderWizard();
    const panel = await screen.findByTestId('ppe-screen');
    expect(panel).not.toHaveTextContent('Використайте:');
    expect(panel.querySelector('ul')).toBeNull();
    expect(panel.querySelector('img')).toHaveAttribute('src', '/ppe/goggles_resp_ears.png');
    fireEvent.click(screen.getByRole('button', { name: 'Готово' }));
    expect(await screen.findByText('КРОК 1: ' + name)).toBeInTheDocument();
    expect(flowInstanceApiMock.completeStep).not.toHaveBeenCalled();
  });

  it('shows the PPE screen before the step, without the step card or checkboxes', async () => {
    renderWizard();

    await waitFor(() => {
      expect(screen.getByTestId('ppe-screen')).toBeInTheDocument();
    });
    expect(screen.getAllByText('Засоби індивідуального захисту').length).toBeGreaterThan(0);
    expect(screen.getByText('Захисні окуляри')).toBeInTheDocument();
    // PPE photo lives on the standalone screen.
    expect(screen.getByAltText(/Засоби індивідуального захисту: захисні окуляри, респіратор, захисні навушники/)).toBeInTheDocument();
    // Step chrome and step fields are NOT rendered yet.
    expect(screen.queryByText(/КРОК 1:/)).not.toBeInTheDocument();
    expect(screen.queryByText('Гільза сформована')).not.toBeInTheDocument();
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument();
  });

  it('«Готово» confirms the PPE, reveals the step and records the acknowledgment', async () => {
    renderWizard();
    await waitFor(() => {
      expect(screen.getByTestId('ppe-screen')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: 'Готово' }));

    await waitFor(() => {
      expect(screen.queryByTestId('ppe-screen')).not.toBeInTheDocument();
    });
    expect(screen.getByText(/КРОК 1: Вакуумне термоформування тестової гільзи/)).toBeInTheDocument();
    // The PPE checkboxes stay off the step card.
    expect(screen.queryByText('Захисні окуляри')).not.toBeInTheDocument();
    expect(screen.getByText('Гільза сформована')).toBeInTheDocument();

    fireEvent.click(screen.getByText('Гільза сформована'));
    fireEvent.click(screen.getByRole('button', { name: /Готово →|Завершити процес/ }));

    await waitFor(() => {
      expect(flowInstanceApiMock.completeStep).toHaveBeenCalled();
    });
    const payload = flowInstanceApiMock.completeStep.mock.calls[0][2] as { values: string };
    expect(JSON.parse(payload.values)).toEqual({
      'f0000044-0000-0000-0000-000000000001': true,
      'f0000042-0000-0000-0000-000000000001': true,
    });
  });

  it('shows the nitrile screen before the TP-UL-02 measurement step', async () => {
    const measurementStep = {
      id: 'e0000100-0000-0000-0000-000000000100',
      name: 'Зняття мірок (з пацієнтом)',
      stepType: 'MEASUREMENT',
      mandatory: true,
      allowBackward: true,
      autoStartTimer: true,
      normDurationMin: 30,
      elements: [
        {
          id: 'f0000400-0000-0000-0000-000000000400',
          elementType: 'STEP_MESSAGE',
          label: 'Нагадування: нітрилові рукавички',
          required: false,
          unit: null,
          minValue: null,
          maxValue: null,
          minCount: null,
          maxCount: null,
          regexPattern: null,
          options: null,
          mimeTypes: null,
          maxSizeMb: null,
        },
      ],
    };
    flowInstanceApiMock.getById.mockResolvedValue({
      data: inProgressInstance({
        currentStepId: measurementStep.id,
        currentStepName: measurementStep.name,
        templateName: 'TP-UL-02',
      }),
    });
    flowInstanceApiMock.getSnapshot.mockResolvedValue({ data: snapshotWith(measurementStep) });

    renderWizard();
    await waitFor(() => {
      expect(screen.getByTestId('ppe-screen')).toBeInTheDocument();
    });
    expect(screen.getByAltText(/нітрилові рукавички/i)).toBeInTheDocument();
    expect(screen.queryByText('Використайте:')).not.toBeInTheDocument();
    // The measurement blank is not rendered before the confirmation.
    expect(screen.queryByTestId('upper-limb-form1-panel')).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Готово' }));
    await waitFor(() => {
      expect(screen.getByTestId('upper-limb-form1-panel')).toBeInTheDocument();
    });
    // A pure nitrile reminder is not repeated inside the step card.
    expect(screen.queryByText('Нагадування: нітрилові рукавички')).not.toBeInTheDocument();
  });

  it('keeps the inline PPE panel for a lower-limb snapshot', async () => {
    const genericStep = {
      ...ppeStep,
      id: 'step-ll-1',
      name: 'Термоформування тестової гільзи',
    };
    flowInstanceApiMock.getById.mockResolvedValue({
      data: inProgressInstance({
        currentStepId: genericStep.id,
        currentStepName: genericStep.name,
        templateName: 'TP-LL-02',
      }),
    });
    flowInstanceApiMock.getSnapshot.mockResolvedValue({
      data: { ...snapshotWith(genericStep), productType: 'LOWER_LIMB' },
    });
    renderWizard();

    await waitFor(() => {
      expect(
        screen.getByText(/КРОК 1: Термоформування тестової гільзи/),
      ).toBeInTheDocument();
    });
    expect(screen.queryByTestId('ppe-screen')).not.toBeInTheDocument();
    expect(screen.getByText(/Захисні окуляри/)).toBeInTheDocument();
  });

  it('renders a document link only when the template carries a URL', async () => {
    const stepWithLink = {
      ...ppeStep,
      id: 'step-link-1',
      name: 'Складання прототипу протеза',
      elements: [
        ...ppeStep.elements,
        {
          id: 'f0000458-0000-0000-0000-000000000458',
          elementType: 'DOCUMENT_LINK',
          label: 'Відкрити операційну карту',
          required: false,
          unit: null,
          minValue: null,
          maxValue: null,
          minCount: null,
          maxCount: null,
          regexPattern: null,
          options: ['https://confluence.example/display/OK/UL-02'],
          mimeTypes: null,
          maxSizeMb: null,
        },
      ],
    };
    flowInstanceApiMock.getById.mockResolvedValue({
      data: inProgressInstance({ currentStepId: stepWithLink.id, currentStepName: stepWithLink.name }),
    });
    flowInstanceApiMock.getSnapshot.mockResolvedValue({ data: snapshotWith(stepWithLink) });

    renderWizard();
    await waitFor(() => {
      expect(screen.getByTestId('ppe-screen')).toBeInTheDocument();
    });
    fireEvent.click(screen.getByRole('button', { name: 'Готово' }));

    const link = await screen.findByTestId('document-link');
    expect(link).toHaveAttribute('href', 'https://confluence.example/display/OK/UL-02');
    expect(link).toHaveAttribute('target', '_blank');
    expect(link).toHaveTextContent('Відкрити операційну карту');
  });

  it('hides the document link while its URL is not configured yet', async () => {
    const stepWithEmptyLink = {
      ...ppeStep,
      id: 'step-link-2',
      name: 'Формування комплектації протеза',
      elements: [
        ...ppeStep.elements,
        {
          id: 'f0000457-0000-0000-0000-000000000457',
          elementType: 'DOCUMENT_LINK',
          label: 'Відкрити специфікацію виробу',
          required: false,
          unit: null,
          minValue: null,
          maxValue: null,
          minCount: null,
          maxCount: null,
          regexPattern: null,
          options: null,
          mimeTypes: null,
          maxSizeMb: null,
        },
      ],
    };
    flowInstanceApiMock.getById.mockResolvedValue({
      data: inProgressInstance({
        currentStepId: stepWithEmptyLink.id,
        currentStepName: stepWithEmptyLink.name,
      }),
    });
    flowInstanceApiMock.getSnapshot.mockResolvedValue({ data: snapshotWith(stepWithEmptyLink) });

    renderWizard();
    await waitFor(() => {
      expect(screen.getByTestId('ppe-screen')).toBeInTheDocument();
    });
    fireEvent.click(screen.getByRole('button', { name: 'Готово' }));

    await waitFor(() => {
      expect(screen.getByText(/КРОК 1:/)).toBeInTheDocument();
    });
    expect(screen.queryByTestId('document-link')).not.toBeInTheDocument();
  });
});