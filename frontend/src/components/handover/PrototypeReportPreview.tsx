import { useState } from 'react';
import { PrototypeMeetingSnapshot } from './PrototypeMeeting';
import { Button } from '../ui/button';
import { Dialog, DialogContent, DialogDescription, DialogTitle, DialogTrigger } from '../ui/dialog';
import { includedPrototypePatients, prototypeFields, type PrototypeState } from './prototypeModel';
import { PrototypeClinicalSnapshot } from './PrototypeClinicalSnapshot';

/** Review-only report layout: no PDF export, printing, timestamps or signature claims. */
export function PrototypeReportPreview({ state }: { state: PrototypeState }) {
  const [revision, setRevision] = useState<number | null>(null);
  const snapshot = state.snapshots.find(item => item.revision === revision) ?? state.snapshots.at(-1);
  return (
    <Dialog>
      <DialogTrigger render={<Button variant="outline" disabled={!snapshot} />}>
        Попередній перегляд звіту (демо)
      </DialogTrigger>
      <DialogContent mobileFullscreen className="max-h-[90dvh] overflow-auto sm:max-w-2xl md:max-w-3xl">
        <DialogTitle>Звіт за зміну — демонстрація макета</DialogTitle>
        <DialogDescription>
          Не PDF і не остаточний клінічний звіт. Дані лише із зафіксованої деморедакції,
          незалежно від пошуку та фільтрів списку. Формування не підтверджує передачу.
        </DialogDescription>
        {snapshot && (
          <>
            <label>Редакція для перегляду
              <select className="m-2 rounded border p-2" value={snapshot.revision}
                onChange={event => setRevision(Number(event.target.value))}>
                {state.snapshots.map(item => <option key={item.revision} value={item.revision}>{item.revision}</option>)}
              </select>
            </label>
            <p>Відділення та інтервали змін: не погоджені. Контрольний час: відсутній у демо.</p>
            <p>{state.acceptedRevision === snapshot.revision ? 'Завершена (демо)' : 'Передача не завершена (демо)'}</p>
            <p>Зміну здав: демонстраційний здаючий, редакція {snapshot.revision}.</p>
            <p>Зміну прийняв: {state.acceptedRevision === snapshot.revision
              ? `демонстраційний приймач, редакція ${snapshot.revision}.` : 'Очікує прийняття.'}</p>
            <p>Серверні час і персональні підтвердження не створюються.</p>
            <p>Статистика: {snapshot.sourceUnavailable ? 'дані недоступні' : 'джерела не підключені'}.
              Походження змісту: синтетичний UX-приклад.</p>
            {snapshot.fallbackReason && <p>Ручний резерв (демо): {snapshot.fallbackReason}</p>}
            {snapshot.noIssues && <p>Суттєвих питань немає (демо, явно зазначено).</p>}
            <PrototypeMeetingSnapshot meeting={snapshot.meeting} />
            {includedPrototypePatients(snapshot).map(patient => (
              <section key={patient.id} className="space-y-2 rounded border p-3">
                <h3>{patient.name}</h3>
                <p>{patient.reason}</p>
                <dl className="space-y-2">
                  {prototypeFields.map(field => (
                    <div key={field.key}>
                      <dt className="font-medium">{field.label}</dt>
                      <dd className="whitespace-pre-wrap break-words">{snapshot.cards[patient.id][field.key]}</dd>
                    </div>
                  ))}
                </dl>
                <PrototypeClinicalSnapshot sections={snapshot.clinicalSections[patient.id]} patientId={patient.id} />
              </section>
            ))}
            <section aria-label="Доповнення у макеті звіту">
              <h3>Доповнення до обраної редакції</h3>
              {state.amendments.filter(item => item.originalRevision === snapshot.revision).map(item => (
                <div key={item.id}>
                  <p>Доповнення {item.id}: {item.status}. Причина: {item.reason}</p>
                  <p className="whitespace-pre-wrap break-words">{item.content}</p>
                </div>
              ))}
            </section>
            <p>Події неприбуття, повернення та призначення — у демонстраційній історії;
              верстка повного audit/report artifact належить серверним фазам.</p>
          </>
        )}
      </DialogContent>
    </Dialog>
  );
}
