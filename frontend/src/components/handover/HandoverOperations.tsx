import { useState } from 'react';
import { shiftHandoverApi, type HandoverOperations as Operations } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { operationalStatusLabel } from '@/lib/handoverLabels';

export function HandoverOperations({ departmentId }: { departmentId: string }) {
  const [data, setData] = useState<Operations | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(false);
  async function load() {
    setBusy(true); setError(false); setData(null);
    try { setData(await shiftHandoverApi.operations(departmentId)); }
    catch { setError(true); }
    finally { setBusy(false); }
  }
  return <Card className="mt-5">
    <CardHeader><CardTitle>Операційна видимість відділення</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <Button type="button" variant="outline" disabled={busy} onClick={() => void load()}>Оновити операційні показники</Button>
      <p>Лише фактичні локальні записи. Нуль записів не означає відсутність клінічних подій або повне охоплення джерел.</p>
      {error && <Alert variant="destructive"><AlertDescription>Показники недоступні. Числа не підставляються.</AlertDescription></Alert>}
      {data && <dl className="grid gap-3 sm:grid-cols-2">
        {Object.entries({ 'Час вимірювання': data.measuredAt, 'Передач у локальному реєстрі': data.handovers,
          'Незавершені передачі': data.incomplete, 'Неопрацьовані зміни джерел': data.pendingSourceChanges,
          'Незавершені завдання': data.openTasks, 'Сповіщення в очікуванні': data.pendingNotifications,
          'Невдалі спроби сповіщень': data.failedNotifications, 'Клінічне охоплення': data.clinicalCoverage,
          'Правило прострочення передачі': data.overdueRule }).map(([label, value]) => <div key={label}>
          <dt className="font-medium">{label}</dt><dd>{label === 'Клінічне охоплення' || label === 'Правило прострочення передачі'
            ? operationalStatusLabel(String(value)) : value}</dd>
        </div>)}
      </dl>}
      <p role="status">{busy ? 'Завантаження показників…' : data ? 'Показано серверний знімок показників.' : 'Показники не завантажено.'}</p>
    </CardContent>
  </Card>;
}
