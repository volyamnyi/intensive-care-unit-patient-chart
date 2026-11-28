import { useEffect, useState } from 'react';
import { shiftHandoverApi, type HandoverAcceptanceBrief } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';

const SECTIONS: { key: keyof HandoverAcceptanceBrief; label: string }[] = [
  { key: 'specialAttentionPatients', label: 'Пацієнти особливої уваги' },
  { key: 'unresolvedProblems', label: 'Невирішені клінічні питання' },
  { key: 'incompleteOrders', label: 'Незавершені призначення та контроль' },
  { key: 'nextShiftTasks', label: 'Завдання наступній зміні' },
  { key: 'monitoringPatients', label: 'Пацієнти спеціального моніторингу' },
  { key: 'plannedEvacuations', label: 'Заплановані евакуації' },
];

/** The six focus lists the receiving doctor must see before acceptance. */
export function HandoverAcceptanceBrief({ handoverId }: { handoverId: string }) {
  const [data, setData] = useState<HandoverAcceptanceBrief | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    shiftHandoverApi.acceptanceBrief(handoverId)
      .then(value => { if (active) setData(value); })
      .catch(() => { if (active) { setData(null); setError('Брифінг приймаючого недоступний.'); } });
    return () => { active = false; };
  }, [handoverId]);

  return <Card>
    <CardHeader><CardTitle>Що має знати приймаючий</CardTitle></CardHeader>
    <CardContent className="space-y-3">
      <p className="text-sm text-muted-foreground">Шість акцентів пам’ятки; брифінг не замінює особистий перегляд кожної картки.</p>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      {data && <div className="grid gap-3 sm:grid-cols-2">
        {SECTIONS.map(section => <section key={section.key} className="rounded border p-3">
          <h3 className="font-semibold">{section.label}</h3>
          {data[section.key].length === 0 ? <p className="text-sm text-muted-foreground">Немає записів.</p>
            : <ul className="list-disc space-y-1 pl-5 text-sm">{data[section.key].map((item, index) =>
              <li key={`${section.key}:${index}`}>{item}</li>)}</ul>}
        </section>)}
      </div>}
    </CardContent>
  </Card>;
}