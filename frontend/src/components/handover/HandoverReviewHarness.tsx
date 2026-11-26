import { useState } from 'react';
import { Button } from '../ui/button';
import { HandoverPrototype } from './HandoverPrototype';

/** Dev entry composition only; never import into the authenticated application. */
export function HandoverReviewHarness() {
  const [scenario, setScenario] = useState<'patients' | 'empty'>('patients');
  const [run, setRun] = useState(0);
  return (
    <main>
      <div className="flex flex-wrap items-center gap-2 border-b p-4">
        <label>Демонстраційний сценарій (зміна скидає сеанс)
          <select className="m-2 rounded border p-2" value={scenario}
            onChange={event => setScenario(event.target.value as typeof scenario)}>
            <option value="patients">Дві картки</option><option value="empty">Порожня передача</option>
          </select>
        </label>
        <Button variant="outline" onClick={() => setRun(value => value + 1)}>Почати демо заново</Button>
      </div>
      <HandoverPrototype key={`${scenario}-${run}`} scenario={scenario} />
    </main>
  );
}
