import { useEffect, useState } from 'react';
import { shiftHandoverApi, type CurrentHuddle, type HandoverDepartmentOption } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Label } from '@/components/ui/label';
import { PageContainer } from '@/layouts/PageContainer';
import { HandoverMeetingSummary } from '@/components/handover/HandoverMeetingSummary';

/** Nurse-facing huddle: reports the eight meeting metrics, never confirms a doctor's handover. */
export default function NurseHuddlePage() {
  const [departments, setDepartments] = useState<HandoverDepartmentOption[]>([]);
  const [department, setDepartment] = useState('');
  const [huddle, setHuddle] = useState<CurrentHuddle | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let active = true;
    shiftHandoverApi.departments()
      .then(options => {
        if (!active) return;
        setDepartments(options);
        setDepartment(previous => previous || (options.length === 1 ? options[0].id : ''));
      })
      .catch(() => { if (active) setError('Список відділень недоступний. Зверніться до адміністратора.'); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, []);

  useEffect(() => {
    if (!department) { setHuddle(null); return undefined; }
    let active = true;
    setError(null);
    shiftHandoverApi.huddleCurrent(department)
      .then(value => { if (active) setHuddle(value); })
      .catch(() => { if (active) { setHuddle(null); setError('Поточна передача для відділення недоступна.'); } });
    return () => { active = false; };
  }, [department]);

  return <PageContainer className="py-4 sm:py-6">
    <div className="mb-5">
      <h1 className="text-2xl font-semibold">Щоденна 5-хвилинна нарада</h1>
      <p className="mt-1 text-sm text-muted-foreground">
        Медична сестра вносить показники; підтвердження лікарської передачі залишається лише за лікарем.
      </p>
    </div>
    <div className="mb-5 max-w-xl">
      <Label htmlFor="nurse-huddle-department">Відділення</Label>
      <select id="nurse-huddle-department" value={department} disabled={loading}
        onChange={event => setDepartment(event.target.value)}
        className="min-h-11 w-full rounded border bg-background p-2">
        <option value="">{loading ? 'Завантаження…' : 'Оберіть відділення'}</option>
        {departments.map(option => <option key={option.id} value={option.id}>
          {option.parentName ? `${option.parentName} → ${option.name}` : option.name}
        </option>)}
      </select>
    </div>
    {error && <Alert variant="destructive" className="mb-5"><AlertDescription>{error}</AlertDescription></Alert>}
    {huddle ? <HandoverMeetingSummary handoverId={huddle.handoverId} canAttest /> : !error &&
      <Alert><AlertDescription>Оберіть відділення, щоб побачити показники наради.</AlertDescription></Alert>}
  </PageContainer>;
}