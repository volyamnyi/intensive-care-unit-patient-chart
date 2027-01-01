import ArchiveButton from '../../components/prescription/ArchiveButton';
import { useEffect, useState, useCallback, useMemo, useRef } from 'react';
import { useNavigate } from 'react-router-dom';
import { FileText, X, ExternalLink, RotateCcw, Search } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Badge } from '@/components/ui/badge';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Skeleton } from '@/components/ui/skeleton';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogDescription,
  DialogFooter,
} from '@/components/ui/dialog';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import { patientApi } from '../../api/platform';
import { prescriptionApi } from '../../api/medication';
import { getPatientStatusText, getPatientRowClasses } from '../../components/prescription/patientStatus';
import PatientPoolSection from '../../components/prescription/PatientPoolSection';
import { getErrorMessage } from '../../utils/errorMessage';
import { MEDICATION_DEPARTMENTS, MEDICATION_MODULE, type MedicationDepartment } from '../../lib/medicationDepartments';
import type { PatientDto } from '../../types/core';
import type { PrescriptionList } from '../../types/medication';

type Department = MedicationDepartment;

interface PatientRow {
  patient: PatientDto;
  lists: PrescriptionList[];
}

type SortKey = 'id' | 'name' | 'room' | 'bed' | 'doctor' | 'status';

export default function NursePrescriptionPage() {
  useEffect(() => { document.title = 'Призначення — Медсестра'; }, []);
  const navigate = useNavigate();

  const [dept, setDept] = useState<Department>(
    () => (localStorage.getItem('nursePrescDept') as Department) || 'surgery',
  );
  const [rows, setRows] = useState<PatientRow[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [search, setSearch] = useState('');
  const [sortKey, setSortKey] = useState<SortKey>('name');
  const [sortDir, setSortDir] = useState<'asc' | 'desc'>('asc');

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [drawerPatient, setDrawerPatient] = useState<PatientDto | null>(null);
  const [drawerLists, setDrawerLists] = useState<PrescriptionList[]>([]);
  const [deleteDialogOpen, setDeleteDialogOpen] = useState(false);
  const [deleteTarget, setDeleteTarget] = useState<PrescriptionList | null>(null);
  const [closingId, setClosingId] = useState<string | null>(null);
  const [deletingId, setDeletingId] = useState<string | null>(null);
  const abortRef = useRef<AbortController | null>(null);

  const loadPatients = useCallback(async () => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setLoading(true);
    setError(null);
    try {
      // Backend roster (module=medication) already narrows to departments
      // 19/37; the toggle splits the roster client-side without extra calls.
      const res = await patientApi.searchByModule(MEDICATION_MODULE, '', controller.signal);
      const deptPatients = res.data.filter(p => p.departmentId === MEDICATION_DEPARTMENTS[dept]);

      setRows(deptPatients.map(p => ({ patient: p, lists: [] })));

      for (const p of deptPatients) {
        if (controller.signal.aborted) {
          return;
        }
        try {
          const lr = await prescriptionApi.getByPatient(p.id, controller.signal);
          setRows(prev =>
            prev.map(r => r.patient.id === p.id ? { ...r, lists: lr.data.filter(list => !list.imported || list.status === 'Saved') } : r)
          );
        } catch (err) {
          if (controller.signal.aborted) {
            return;
          }
          // prescription not found, leave []
        }
      }
    } catch (err) {
      if (controller.signal.aborted) {
        return;
      }
      setError(getErrorMessage(err, 'Не вдалося завантажити пацієнтів'));
    } finally {
      if (!controller.signal.aborted) {
        setLoading(false);
      }
    }
  }, [dept]);

  useEffect(() => {
    loadPatients();
    return () => {
      abortRef.current?.abort();
    };
  }, [loadPatients]);

  const handleOpenDrawer = (patient: PatientDto, lists: PrescriptionList[]) => {
    setDrawerPatient(patient);
    setDrawerLists(lists);
    setDrawerOpen(true);
  };

  const handleCloseDrawer = () => {
    setDrawerOpen(false);
    setDrawerPatient(null);
    setDrawerLists([]);
  };

  const handleNavigate = (listId: string) => {
    handleCloseDrawer();
    navigate(`/prescriptions/nurse/${listId}`);
  };

  const handleDeptChange = (val: Department) => {
    setDept(val);
    localStorage.setItem('nursePrescDept', val);
  };

  const handleCloseList = async (list: PrescriptionList) => {
    setClosingId(list.id);
    try {
      await prescriptionApi.close(list.id);
      const afterClose = (lists: PrescriptionList[]): PrescriptionList[] => list.imported
        ? lists.filter(l => l.id !== list.id)
        : lists.map(l => l.id === list.id ? { ...l, status: 'Finished' } : l);
      setDrawerLists(afterClose);
      setRows(prev => prev.map(r => ({
        ...r,
        lists: afterClose(r.lists),
      })));
    } catch (err) {
      setError(getErrorMessage(err, 'Не вдалося закрити листок'));
    } finally {
      setClosingId(null);
    }
  };

  const handleDeleteConfirm = async () => {
    if (!deleteTarget) return;
    setDeletingId(deleteTarget.id);
    try {
      await prescriptionApi.delete(deleteTarget.id);
      setDrawerLists(prev => prev.filter(l => l.id !== deleteTarget.id));
      setRows(prev => prev.map(r => ({
        ...r,
        lists: r.lists.filter(l => l.id !== deleteTarget.id),
      })));
    } catch (err) {
      setError(getErrorMessage(err, 'Не вдалося видалити листок'));
    } finally {
      setDeletingId(null);
      setDeleteDialogOpen(false);
      setDeleteTarget(null);
    }
  };

  const toggleSort = (key: SortKey) => {
    if (sortKey === key) {
      setSortDir(d => d === 'asc' ? 'desc' : 'asc');
    } else {
      setSortKey(key);
      setSortDir('asc');
    }
  };

  // Roster rows are patients currently under treatment by construction
  // (backend returns getPatientsUnderTreatment narrowed to 19/37), so a
  // row without lists is still "in progress" — never "planned".
  // A reported MIS stay state (MOV/CMP/…) always wins over list-derived text.
  const getStatusText = (patient: PatientDto, lists: PrescriptionList[]) =>
    getPatientStatusText(patient.patientStatus, lists);

  const formatDate = (dateStr: string | null | undefined): string => {
    if (!dateStr) return '';
    const d = new Date(dateStr);
    return isNaN(d.getTime()) ? '' : d.toLocaleDateString('uk-UA');
  };

  const filteredRows = useMemo(() => {
    let list = rows;
    if (search.trim()) {
      const q = search.toLowerCase();
      list = list.filter(r =>
        r.patient.fullName.toLowerCase().includes(q) ||
        String(r.patient.id).includes(q) ||
        (r.patient.room ?? '').toLowerCase().includes(q) ||
        (r.patient.doctorName ?? '').toLowerCase().includes(q),
      );
    }
    list = [...list].sort((a, b) => {
      let cmp = 0;
      switch (sortKey) {
        case 'id':
          cmp = a.patient.id - b.patient.id;
          break;
        case 'name':
          cmp = a.patient.fullName.localeCompare(b.patient.fullName, 'uk');
          break;
        case 'room':
          cmp = (a.patient.room ?? '').localeCompare(b.patient.room ?? '', 'uk');
          break;
        case 'bed':
          cmp = (a.patient.bed ?? '').localeCompare(b.patient.bed ?? '', 'uk');
          break;
        case 'doctor':
          cmp = (a.patient.doctorName ?? '').localeCompare(b.patient.doctorName ?? '', 'uk');
          break;
        case 'status':
          cmp = getStatusText(a.patient, a.lists).localeCompare(
            getStatusText(b.patient, b.lists), 'uk');
          break;
      }
      return sortDir === 'asc' ? cmp : -cmp;
    });
    return list;
  }, [rows, search, sortKey, sortDir]);

  return (
    <div>
      <div className="mb-5 flex flex-wrap items-center gap-3">
        <h1 className="mr-auto font-brand text-2xl font-bold text-foreground">
          Виконання призначень
        </h1>
        <ArchiveButton />
        <div className="flex flex-wrap items-center gap-1 rounded-lg bg-muted p-1">
          <Button
            variant={dept === 'surgery' ? 'default' : 'ghost'}
            size="sm"
            onClick={() => handleDeptChange('surgery')}
          >
            Хірургія
          </Button>
          <Button
            variant={dept === 'rehab' ? 'default' : 'ghost'}
            size="sm"
            onClick={() => handleDeptChange('rehab')}
          >
            Реабілітація
          </Button>
        </div>
      </div>

      {error && (
        <Alert variant="destructive" className="mb-2">
          <AlertDescription>{error}</AlertDescription>
          <Button variant="ghost" size="sm" onClick={() => loadPatients()}>
            <RotateCcw className="mr-1 size-4" />
            Спробувати ще
          </Button>
        </Alert>
      )}

      <div className="relative mb-4 max-w-xl">
        <Search aria-hidden className="pointer-events-none absolute left-3.5 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" />
        <Input
          placeholder="Пошук пацієнта за ПІБ, ID, палатою або лікарем"
          value={search}
          onChange={e => setSearch(e.target.value)}
          className="h-10 pl-10"
        />
      </div>

      {loading ? (
        <div className="flex flex-col gap-2" data-testid="patients-loading">
          {[0, 1, 2, 3, 4].map(i => (
            <Skeleton key={i} className="h-12 w-full" />
          ))}
        </div>
      ) : (
        <Table className="data-list roster">
          <TableHeader>
            <TableRow>
              <TableHead className="w-[70px]">
                <Button variant="ghost" className="whitespace-nowrap p-0 font-semibold" onClick={() => toggleSort('id')}>
                  Номер {sortKey === 'id' && (sortDir === 'asc' ? '↑' : '↓')}
                </Button>
              </TableHead>
              <TableHead>
                <Button variant="ghost" className="whitespace-nowrap p-0 font-semibold" onClick={() => toggleSort('name')}>
                  Пацієнт {sortKey === 'name' && (sortDir === 'asc' ? '↑' : '↓')}
                </Button>
              </TableHead>
              <TableHead className="w-[120px]">
                <Button variant="ghost" className="whitespace-nowrap p-0 font-semibold" onClick={() => toggleSort('room')}>
                  Палата {sortKey === 'room' && (sortDir === 'asc' ? '↑' : '↓')}
                </Button>
              </TableHead>
              <TableHead className="w-[90px]">
                <Button variant="ghost" className="whitespace-nowrap p-0 font-semibold" onClick={() => toggleSort('bed')}>
                  Ліжко {sortKey === 'bed' && (sortDir === 'asc' ? '↑' : '↓')}
                </Button>
              </TableHead>
              <TableHead className="w-[160px]">
                <Button variant="ghost" className="whitespace-nowrap p-0 font-semibold" onClick={() => toggleSort('doctor')}>
                  Лікар {sortKey === 'doctor' && (sortDir === 'asc' ? '↑' : '↓')}
                </Button>
              </TableHead>
              <TableHead className="w-[110px]">
                <Button variant="ghost" className="whitespace-nowrap p-0 font-semibold" onClick={() => toggleSort('status')}>
                  Статус {sortKey === 'status' && (sortDir === 'asc' ? '↑' : '↓')}
                </Button>
              </TableHead>
              <TableHead className="w-[130px]">Дії</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {filteredRows.length === 0 ? (
              <TableRow>
                <TableCell colSpan={7} className="text-center">
                  <span className="block py-6 text-muted-foreground">
                    {search ? 'Пацієнтів не знайдено' : 'Немає пацієнтів у відділенні'}
                  </span>
                </TableCell>
              </TableRow>
            ) : (
              filteredRows.map(row => (
                <TableRow key={row.patient.id} className={getPatientRowClasses(row.patient.patientStatus)}>
                  <TableCell>{row.patient.id}</TableCell>
                  <TableCell>
                    <span className="block min-w-40 max-w-80 whitespace-normal wrap-anywhere font-medium">{row.patient.fullName}</span>
                  </TableCell>
                  <TableCell>{row.patient.room || '—'}</TableCell>
                  <TableCell>{row.patient.bed || '—'}</TableCell>
                  <TableCell className="person-cell">{row.patient.doctorName || '—'}</TableCell>
                  <TableCell><span className="roster-status">{getStatusText(row.patient, row.lists)}</span></TableCell>
                  <TableCell>
                    <Button
                        size="sm"
                        className="rounded-full px-3 text-[0.8125rem] font-medium normal-case"
                        variant="outline"
                        onClick={() => handleOpenDrawer(row.patient, row.lists)}
                      >
                        <FileText className="mr-1 size-4" />
                        Відкрити
                    </Button>
                  </TableCell>
                </TableRow>
              ))
            )}
          </TableBody>
        </Table>
      )}
      <PatientPoolSection onOpenDrawer={handleOpenDrawer} storageKey="nursePrescPool" />

      {/* Drawer */}
      {drawerOpen && (
        <>
          <div className="fixed inset-0 z-40 bg-black/30" onClick={handleCloseDrawer} />
          <div className="fixed right-0 top-0 z-50 flex h-dvh w-[90vw] flex-col wrap-anywhere border-l bg-card shadow-floating sm:w-[420px]">
            <div className="flex items-center justify-between border-b p-4">
              <div>
                <div className="font-brand text-lg font-bold leading-tight">{drawerPatient?.fullName}</div>
                <div className="text-xs text-muted-foreground">
                  ID: {drawerPatient?.id} · {drawerPatient?.room || '—'} · {drawerPatient?.bed || '—'}
                </div>
              </div>
              <Button variant="ghost" size="icon" onClick={handleCloseDrawer}>
                <X className="size-4" />
              </Button>
            </div>

            <div className="min-h-0 flex-1 overflow-auto p-3">
              <div className="mb-1.5 text-[11px] font-medium uppercase tracking-[0.5px] text-muted-foreground">
                Листки призначень ({drawerLists.length})
              </div>

              {drawerPatient && <ArchiveButton patientId={drawerPatient.id} />}
              {drawerLists.length === 0 ? (
                <div className="py-4 text-center text-muted-foreground">Немає листків призначень</div>
              ) : (
                <div className="flex flex-col gap-1">
                  {drawerLists.map(pl => (
                    <div key={pl.id} className="rounded-xl border bg-card p-0">
                      <button
                        className="flex w-full flex-col gap-1 rounded-xl px-3 py-2 text-left hover:bg-muted/50"
                        onClick={() => handleNavigate(pl.id)}
                      >
                        <div className="flex items-center gap-1">
                          <FileText className="size-4 text-primary" />
                          <span className="text-sm font-semibold">{pl.documentName}</span>
                          {pl.imported && <Badge variant="outline" className="text-xs">(Імпортований)</Badge>}
                        </div>
                        <div className="flex items-center gap-1">
                          <Badge
                            variant={pl.status === 'Finished' ? 'outline' : 'default'}
                            className="h-5 px-1.5 text-[10px]"
                          >
                            {pl.status === 'Finished' ? 'Завершено' : 'В ході'}
                          </Badge>
                          <span className="text-xs text-muted-foreground">
                            {formatDate(pl.updatedAt || pl.createdAt)}
                          </span>
                        </div>
                      </button>
                      <div className="flex justify-end gap-0.5 px-3 pb-1">
                        <Button size="sm" variant="ghost" onClick={() => handleNavigate(pl.id)}>
                          <ExternalLink className="mr-1 size-3" />
                          Відкрити
                        </Button>
                        {pl.status !== 'Finished' && (
                          <Button
                            size="sm"
                            variant="ghost"
                            className="text-amber-600 hover:text-amber-700"
                            disabled={closingId === pl.id}
                            onClick={() => handleCloseList(pl)}
                          >
                            {closingId === pl.id ? '...' : 'Закрити'}
                          </Button>
                        )}
                        <Button
                          size="sm"
                          variant="ghost"
                          className="text-destructive hover:text-destructive"
                          disabled={deletingId === pl.id}
                          onClick={() => { setDeleteTarget(pl); setDeleteDialogOpen(true); }}
                        >
                          {deletingId === pl.id ? '...' : 'Видалити'}
                        </Button>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>
        </>
      )}

      <Dialog open={deleteDialogOpen} onOpenChange={setDeleteDialogOpen}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Видалити листок?</DialogTitle>
            <DialogDescription>
              Ви впевнені, що хочете видалити листок &laquo;{deleteTarget?.documentName}&raquo;? Цю дію не можна скасувати.
            </DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button variant="outline" onClick={() => setDeleteDialogOpen(false)}>Скасувати</Button>
            <Button variant="destructive" onClick={handleDeleteConfirm} disabled={deletingId === deleteTarget?.id}>
              {deletingId === deleteTarget?.id ? 'Видалення...' : 'Видалити'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}
