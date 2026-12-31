import { useState } from 'react';
import { Button } from '@/components/ui/button';
import type { PrescriptionItem } from '../../types/medication';
import { getErrorMessage } from '../../utils/errorMessage';
import { AdministrationRouteSelect } from './AdministrationRouteSelect';

export const PENDING_ROUTE = 'Потребує уточнення';

type Props = {
  items: Pick<PrescriptionItem, 'id' | 'medicineName' | 'medicineMethod' | 'regime' | 'sortOrder'>[];
  finished: boolean;
  onConfirm?: (itemId: string, method: string) => Promise<void>;
};

export default function RouteReview({ items, finished, onConfirm }: Props) {
  const pending = items.filter(item => item.medicineMethod === PENDING_ROUTE);
  const [selected, setSelected] = useState<Record<string, string>>({});
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  if (!pending.length) return null;

  async function confirm(id: string) {
    if (saving || finished || !onConfirm || !selected[id]) return;
    setSaving(true);
    setError('');
    try {
      await onConfirm(id, selected[id]);
      setSelected(prev => ({ ...prev, [id]: '' }));
    } catch (e) {
      setError(getErrorMessage(e, 'Не вдалося підтвердити спосіб введення. Оновіть листок.'));
    } finally {
      setSaving(false);
    }
  }

  return <section className="my-3 space-y-2 rounded-xl border border-amber-500/50 bg-amber-500/10 p-4 text-sm">
    <h2 className="font-semibold">Спосіб введення потребує уточнення ({pending.length})</h2>
    <p>{finished ? 'Листок завершено. Уточнення недоступне.' :
      'Виконання цих призначень заблоковано до підтвердження лікарем.'}</p>
    {!finished && onConfirm && <p>Звірте кожен рядок з оригіналом призначення. Підтверджений спосіб діятиме для всіх доз цього рядка.</p>}
    {pending.map(item => <div key={item.id} className="flex flex-wrap items-center gap-2 border-t py-2">
      <div className="min-w-0 flex-1 basis-48 break-words">
        <strong>№{item.sortOrder + 1} · {item.medicineName}</strong>
        {item.regime && <p>{item.regime}</p>}
      </div>
      {!finished && onConfirm && <>
        <AdministrationRouteSelect value={selected[item.id] ?? ''} disabled={saving}
          onChange={method => setSelected(prev => ({ ...prev, [item.id]: method }))} />
        <Button disabled={saving || !selected[item.id]} onClick={() => void confirm(item.id)}>
          Підтвердити спосіб
        </Button>
      </>}
    </div>)}
    {error && <p role="alert" className="text-destructive">{error}</p>}
  </section>;
}
