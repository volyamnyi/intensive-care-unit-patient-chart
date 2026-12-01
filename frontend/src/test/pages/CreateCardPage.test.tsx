import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { ThemeModeProvider } from '../../styles/ThemeContext';
import CreateCardPage from '../../pages/doctor/CreateCardPage';
import type { PatientDto } from '../../types/core';

const mockNavigate = vi.fn();
const mockCreate = vi.fn();
const mockDepartments = vi.fn();
const mockPatientSearch = vi.fn();

vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual('react-router-dom');
  return { ...actual, useNavigate: () => mockNavigate };
});

vi.mock('../../api/icu', () => ({
  episodeApi: { create: (...args: unknown[]) => mockCreate(...args) },
}));

vi.mock('../../api/shiftHandover', () => ({
  shiftHandoverApi: { departments: (...args: unknown[]) => mockDepartments(...args) },
}));

vi.mock('../../components/common/PatientSearch', () => ({
  default: ({ onSelect }: { onSelect: (p: PatientDto) => void }) => {
    mockPatientSearch(onSelect);
    return <div data-testid="patient-search">PatientSearch</div>;
  },
}));

const testPatient: PatientDto = {
  id: 13372,
  fullName: 'Сидоренко Василь Тестович',
  birthDate: '1962-07-08T00:00:00',
  sexCode: 'MAL',
  address: 'Україна, Дніпропетровська область, Васильківський р-н',
  phone: '380631234567',
  email: 'vasyl.syd@mail.com',
  bloodGroup: 'O',
  rhFactor: 'NEG',
  departmentId: 19,
  room: '411A-Тестова',
  bed: 'Ліжко №1',
  doctorName: 'Ямний В. М.',
};

function renderPage() {
  return render(
    <ThemeModeProvider>
      <MemoryRouter>
        <CreateCardPage />
      </MemoryRouter>
    </ThemeModeProvider>
  );
}

describe('CreateCardPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockDepartments.mockResolvedValue([{
      id: 'd1', name: 'Хірургія', parentName: null, misDepartmentId: 19, member: true,
      managesAssignments: true, activeEpisodes: 1, lastHandoverDate: null,
    }]);
  });

  it('renders the page title', () => {
    renderPage();
    expect(screen.getByText('Нова карта інтенсивної терапії')).toBeInTheDocument();
  });

  it('sets document title on mount', () => {
    renderPage();
    expect(document.title).toBe('ВАІТ — Нова карта');
  });

  it('renders PatientSearch component', () => {
    renderPage();
    expect(screen.getByTestId('patient-search')).toBeInTheDocument();
  });

  it('shows patient data fields when a patient is selected', async () => {
    renderPage();
    const onSelect = mockPatientSearch.mock.calls[0][0];
    onSelect(testPatient);
    await waitFor(() => {
      expect(screen.getByLabelText('ПІП')).toBeInTheDocument();
      expect(screen.getByLabelText('Дата народження')).toBeInTheDocument();
      expect(screen.getByLabelText('Стать')).toBeInTheDocument();
      expect(screen.getByLabelText('Група крові')).toBeInTheDocument();
      expect(screen.getByLabelText('Rezus')).toBeInTheDocument();
    });
  });

  it('shows patient data values when patient is selected', async () => {
    renderPage();
    const onSelect = mockPatientSearch.mock.calls[0][0];
    onSelect(testPatient);
    await waitFor(() => {
      expect(screen.getByDisplayValue('Сидоренко Василь Тестович')).toBeInTheDocument();
      expect(screen.getByDisplayValue('1962-07-08T00:00:00')).toBeInTheDocument();
      expect(screen.getByDisplayValue('Чол')).toBeInTheDocument();
      expect(screen.getByDisplayValue('O')).toBeInTheDocument();
      expect(screen.getByDisplayValue('NEG')).toBeInTheDocument();
    });
  });

  it('shows create and cancel buttons when patient is selected', async () => {
    renderPage();
    const onSelect = mockPatientSearch.mock.calls[0][0];
    onSelect(testPatient);
    await waitFor(() => {
      expect(screen.getByText('Створити карту')).toBeInTheDocument();
      expect(screen.getByText('Скасувати')).toBeInTheDocument();
    });
  });

  it('calls episodeApi.create and navigates on create', async () => {
    mockCreate.mockResolvedValue({ data: { id: 'ep-1' } });
    renderPage();
    const onSelect = mockPatientSearch.mock.calls[0][0];
    onSelect(testPatient);
    await waitFor(() => expect(screen.getByText('Створити карту')).toBeInTheDocument());
    await userEvent.click(screen.getByText('Створити карту'));
    await waitFor(() => {
      expect(mockCreate).toHaveBeenCalledWith(expect.objectContaining({
        patientId: 13372,
        departmentId: 'd1',
        admissionDate: expect.any(String),
      }));
      expect(mockNavigate).toHaveBeenCalledWith('/icu/doctor/episode/ep-1');
    });
  });

  it('shows error alert on create failure', async () => {
    mockCreate.mockRejectedValue(new Error('fail'));
    renderPage();
    const onSelect = mockPatientSearch.mock.calls[0][0];
    onSelect(testPatient);
    await waitFor(() => expect(screen.getByText('Створити карту')).toBeInTheDocument());
    await userEvent.click(screen.getByText('Створити карту'));
    await waitFor(() => {
      expect(screen.getByText('Помилка створення карти')).toBeInTheDocument();
    });
  });

  it('navigates to /icu/doctor on cancel', async () => {
    renderPage();
    const onSelect = mockPatientSearch.mock.calls[0][0];
    onSelect(testPatient);
    await waitFor(() => expect(screen.getByText('Скасувати')).toBeInTheDocument());
    await userEvent.click(screen.getByText('Скасувати'));
    expect(mockNavigate).toHaveBeenCalledWith('/icu/doctor');
  });
});
