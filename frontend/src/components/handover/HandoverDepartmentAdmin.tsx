import { useEffect, useState } from 'react';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Label } from '@/components/ui/label';
import { shiftHandoverApi, type HandoverDepartmentMember, type HandoverDepartmentOption } from '@/api/shiftHandover';
import { userApi } from '@/api/platform';
import { HANDOVER_MIS_DEPARTMENTS } from '@/lib/handoverDepartments';
import type { User } from '@/types/core';
import { getErrorMessage, isConflictError } from '@/utils/errorMessage';

/**
 * Administrator-only bootstrap for the shift-handover module.
 *
 * Departments and their doctor memberships are not seeded automatically: a department must be
 * registered, and doctors must be assigned explicitly. Without this step the department dropdown
 * on the shift-handover page stays empty for everyone.
 *
 * Only the two production MIS departments are offered (Хірургія = 19, Реабілітація = 37); their
 * names are fixed, so the administrator chooses a department instead of typing a name or MIS id.
 */
export function HandoverDepartmentAdmin({ onChanged }: { onChanged?: () => void }) {
  const [departments, setDepartments] = useState<HandoverDepartmentOption[]>([]);
  const [doctors, setDoctors] = useState<User[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const [misId, setMisId] = useState('');

  const [selected, setSelected] = useState<string | null>(null);
  const [members, setMembers] = useState<Record<string, HandoverDepartmentMember[]>>({});
  const [drafts, setDrafts] = useState<Record<string, Record<number, { active: boolean; manages: boolean; version: number }>>>({});

  const [notice, setNotice] = useState<string | null>(null);

  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      const [deps, docs] = await Promise.all([shiftHandoverApi.registryDepartments(), userApi.getDoctors()]);
      setDepartments(deps);
      setDoctors(docs.data.filter((u) => u.role === 'DOCTOR' || u.role === 'HEAD_OF_DEPARTMENT' || u.role === 'ADMINISTRATOR'));
    } catch (err) {
      setError(getErrorMessage(err, 'Не вдалося завантажити дані'));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => { void load(); }, []);

  const registeredMisIds = new Set(
    departments.map((department) => department.misDepartmentId).filter((id): id is number => id != null),
  );
  const availableDepartments = HANDOVER_MIS_DEPARTMENTS.filter((department) =>
    !registeredMisIds.has(department.misDepartmentId)
    && !departments.some((row) => row.misDepartmentId == null && row.name.trim() === department.name));
  const selectedMisId = availableDepartments.some((department) => String(department.misDepartmentId) === misId)
    ? misId
    : String(availableDepartments[0]?.misDepartmentId ?? '');

  const register = async () => {
    const department = availableDepartments.find((option) => String(option.misDepartmentId) === selectedMisId);
    if (!department) {
      setError('Обидва відділення вже зареєстровані.');
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const created = await shiftHandoverApi.registerDepartment(crypto.randomUUID(), {
        name: department.name, parentName: null, misDepartmentId: department.misDepartmentId,
      });
      await load();
      onChanged?.();
      setNotice(created.created
        ? `Відділення «${created.name}» зареєстровано. Протилежна роль (HOD/адміністратори) призначена автоматично; перевірте список нижче.`
        : `Відділення «${created.name}» уже було зареєстроване — дані оновлено, повторного запису не створено. Список членів оновлено нижче.`);
      await openMembers(created.departmentId, true);
    } catch (err) {
      if (isConflictError(err)) {
        await load();
        setError('Відділення вже зареєстроване — список оновлено. Оберіть відділення, яке ще не зареєстроване, або перевірте члени нижче.');
      } else {
        setError(getErrorMessage(err, 'Не вдалося зареєструвати відділення'));
      }
    } finally {
      setBusy(false);
    }
  };

  const openMembers = async (departmentId: string, force = false) => {
    setSelected(departmentId);
    if (!force && members[departmentId]) return;
    try {
      const list = await shiftHandoverApi.departmentMembers(departmentId);
      setMembers((prev) => ({ ...prev, [departmentId]: list }));
      const map: Record<number, { active: boolean; manages: boolean; version: number }> = {};
      for (const m of list) map[m.userId] = { active: m.active, manages: m.managesAssignments, version: m.version };
      setDrafts((prev) => ({ ...prev, [departmentId]: map }));
    } catch (err) {
      setError(getErrorMessage(err, 'Не вдалося завантажити членів відділення'));
    }
  };

  const toggleDraft = (departmentId: string, userId: number, field: 'active' | 'manages') => {
    setDrafts((prev) => {
      const cur = prev[departmentId] ?? {};
      const existing = cur[userId] ?? { active: false, manages: false, version: -1 };
      return { ...prev, [departmentId]: { ...cur, [userId]: { ...existing, [field]: !existing[field] } } };
    });
  };

  const saveMember = async (departmentId: string, userId: number) => {
    const d = drafts[departmentId]?.[userId] ?? { active: false, manages: false, version: -1 };
    setBusy(true);
    setError(null);
    try {
      await shiftHandoverApi.assignDepartmentMember(departmentId, userId, {
        active: d.active, managesAssignments: d.manages, expectedVersion: d.version, requestKey: crypto.randomUUID(),
        reason: 'Призначення через інтерфейс адміністратора',
      });
      await openMembers(departmentId, true);
      await load();
      onChanged?.();
    } catch (err) {
      setError(getErrorMessage(err, 'Не вдалося зберегти призначення'));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Card className="mb-5" data-testid="handover-department-admin">
      <CardHeader><CardTitle>Керування відділеннями (адміністратор)</CardTitle></CardHeader>
      <CardContent className="space-y-4">
        {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
        {notice && <Alert><AlertDescription>{notice}</AlertDescription></Alert>}

        <div className="max-w-sm space-y-1">
          <Label htmlFor="hd-department">Відділення</Label>
          <select id="hd-department" value={selectedMisId} disabled={busy || loading || !selectedMisId}
            onChange={(event) => setMisId(event.target.value)}
            className="min-h-11 w-full rounded border bg-background p-2">
            {!selectedMisId && <option value="">Усі відділення вже зареєстровані</option>}
            {HANDOVER_MIS_DEPARTMENTS.map((department) => {
              const registered = !availableDepartments.some(
                (option) => option.misDepartmentId === department.misDepartmentId,
              );
              return (
                <option key={department.misDepartmentId} value={department.misDepartmentId} disabled={registered}>
                  {department.name} (MIS {department.misDepartmentId}){registered ? ' — вже зареєстровано' : ''}
                </option>
              );
            })}
          </select>
        </div>
        <Button onClick={register} disabled={busy || loading || !selectedMisId}>Зареєструвати відділення</Button>

        {loading && <p className="text-sm text-muted-foreground">Завантаження…</p>}

        <ul className="space-y-2">
          {departments.map((d) => (
            <li key={d.id} className="rounded border p-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <div className="font-medium">
                    {d.parentName && d.parentName !== d.name ? `${d.parentName} → ${d.name}` : d.name}
                  </div>
                  <div className="text-xs text-muted-foreground">
                    {d.misDepartmentId != null ? `MIS ${d.misDepartmentId}` : 'MIS не вказано'} · активних листків: {d.activeEpisodes ?? 0}
                  </div>
                </div>
                <Button variant="outline" size="sm" onClick={() => openMembers(d.id)} disabled={busy}>
                  {selected === d.id ? 'Оновити членів' : 'Призначити лікарів'}
                </Button>
              </div>
              {selected === d.id && (
                <div className="mt-3 space-y-2">
                  {doctors.map((doc) => {
                    const dr = drafts[d.id]?.[doc.id] ?? { active: false, manages: false, version: -1 };
                    const isMember = (members[d.id] ?? []).some((m) => m.userId === doc.id);
                    return (
                      <div key={doc.id} className="flex flex-wrap items-center gap-3 rounded bg-muted/40 p-2">
                        <div className="flex-1 text-sm">
                          {doc.fullName} <span className="text-muted-foreground">({doc.login})</span>
                          {isMember && <span className="ml-2 text-xs text-muted-foreground">призначено</span>}
                        </div>
                        <label className="flex items-center gap-1 text-sm">
                          <input type="checkbox" checked={dr.active} onChange={() => toggleDraft(d.id, doc.id, 'active')} />
                          активний
                        </label>
                        <label className="flex items-center gap-1 text-sm">
                          <input type="checkbox" checked={dr.manages} onChange={() => toggleDraft(d.id, doc.id, 'manages')} />
                          керує призначеннями
                        </label>
                        <Button size="sm" variant="secondary" onClick={() => saveMember(d.id, doc.id)} disabled={busy}>
                          Зберегти
                        </Button>
                      </div>
                    );
                  })}
                </div>
              )}
            </li>
          ))}
        </ul>
      </CardContent>
    </Card>
  );
}