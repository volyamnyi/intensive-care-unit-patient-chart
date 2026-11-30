import { useEffect, useState } from 'react';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { shiftHandoverApi, type HandoverDepartmentMember, type HandoverDepartmentOption } from '@/api/shiftHandover';
import { userApi } from '@/api/platform';
import type { User } from '@/types/core';
import { getErrorMessage } from '@/utils/errorMessage';

/**
 * Administrator-only bootstrap for the shift-handover module.
 *
 * Departments and their doctor memberships are not seeded automatically: a department must be
 * registered with a MIS id, and doctors must be assigned explicitly. Without this step the
 * department dropdown on the shift-handover page stays empty for everyone.
 */
export function HandoverDepartmentAdmin() {
  const [departments, setDepartments] = useState<HandoverDepartmentOption[]>([]);
  const [doctors, setDoctors] = useState<User[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const [name, setName] = useState('');
  const [parentName, setParentName] = useState('');
  const [misId, setMisId] = useState('19');

  const [selected, setSelected] = useState<string | null>(null);
  const [members, setMembers] = useState<Record<string, HandoverDepartmentMember[]>>({});
  const [drafts, setDrafts] = useState<Record<string, Record<number, { active: boolean; manages: boolean; version: number }>>>({});

  const [notice, setNotice] = useState<string | null>(null);

  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      const [deps, docs] = await Promise.all([shiftHandoverApi.departments(), userApi.getDoctors()]);
      setDepartments(deps);
      setDoctors(docs.data.filter((u) => u.role === 'DOCTOR' || u.role === 'HEAD_OF_DEPARTMENT' || u.role === 'ADMINISTRATOR'));
    } catch (err) {
      setError(getErrorMessage(err, 'Не вдалося завантажити дані'));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => { void load(); }, []);

  const register = async () => {
    const trimmed = name.trim();
    const mis = Number(misId);
    if (!trimmed || !Number.isSafeInteger(mis) || mis <= 0) {
      setError('Вкажіть назву і коректний MIS-id відділення.');
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const created = await shiftHandoverApi.registerDepartment(crypto.randomUUID(), {
        name: trimmed, parentName: parentName.trim() || null, misDepartmentId: mis,
      });
      setName(''); setParentName('');
      await load();
      await openMembers(created.departmentId);
      setNotice(`Відділення «${created.name}» зареєстровано. Протилежна роль (HOD/адміністратори) призначена автоматично; перевірте список нижче.`);
    } catch (err) {
      setError(getErrorMessage(err, 'Не вдалося зареєструвати відділення'));
    } finally {
      setBusy(false);
    }
  };

  const openMembers = async (departmentId: string) => {
    setSelected(departmentId);
    if (members[departmentId]) return;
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
      await openMembers(departmentId);
      await load();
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

        <div className="grid gap-3 sm:grid-cols-3">
          <div className="space-y-1">
            <Label htmlFor="hd-name">Назва відділення</Label>
            <Input id="hd-name" value={name} onChange={(e) => setName(e.target.value)} placeholder="Хірургія" />
          </div>
          <div className="space-y-1">
            <Label htmlFor="hd-parent">Батьківська назва</Label>
            <Input id="hd-parent" value={parentName} onChange={(e) => setParentName(e.target.value)} placeholder="Хірургія" />
          </div>
          <div className="space-y-1">
            <Label htmlFor="hd-mis">MIS-id відділення</Label>
            <Input id="hd-mis" type="number" value={misId} onChange={(e) => setMisId(e.target.value)} placeholder="19" />
          </div>
        </div>
        <Button onClick={register} disabled={busy || loading}>Зареєструвати відділення</Button>

        {loading && <p className="text-sm text-muted-foreground">Завантаження…</p>}

        <ul className="space-y-2">
          {departments.map((d) => (
            <li key={d.id} className="rounded border p-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <div className="font-medium">{d.parentName ? `${d.parentName} → ${d.name}` : d.name}</div>
                  <div className="text-xs text-muted-foreground">id: {d.id} · активних листків: {d.activeEpisodes ?? 0}</div>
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