import { useState } from 'react';
import { Button } from '../ui/button';
import { Dialog, DialogContent, DialogDescription, DialogTitle, DialogTrigger } from '../ui/dialog';

const sections = [
  ['Особлива увага', 'Що сталося → що зроблено → поточний стан → подальша дія.'],
  ['Позапланові призначення', 'Причина, час призначення/виконання, контроль і посилання на первинний запис.'],
  ['Консультації та обстеження', 'Результат, очікувані дані, хто переглядає та виконує наступну дію.'],
  ['Процедури та перев’язки', 'Потрібна дія, строк/умова, відповідальний і причина невиконання.'],
  ['Евакуації', 'Погодження, дата, час бригади або «невідомо», підготовка, супровід і невирішені питання.'],
  ['Реконструктивні втручання', 'Локалізація клаптя, методика, останній результат/час, чинне призначення, версія протоколу, спільний огляд або причина його відсутності.'],
  ['Невиконані завдання', 'Стабільний taskId, дія, строк/умова, відповідальний, ризики й причина невиконання.'],
] as const;

/** Layout content for review only; no clinical data fetch or generated recommendations. */
export function PrototypeContext({ unavailable }: { unavailable: boolean }) {
  const [zoom, setZoom] = useState(100);
  return (
    <div className="space-y-3">
      <p>Відділення: демонстраційне. Вихідна → вхідна зміна: інтервали не погоджені.</p>
      <p>Таймер і прострочення не розраховуються без погодженого розкладу.</p>
      <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-4">
        {['Пацієнти ППР', 'Нові госпіталізації', 'Виписки', 'Переведення у ВАІТ'].map(label => (
          <div key={label} className="rounded border p-3">
            <h2>{label}</h2>
            <p>{unavailable ? 'Дані недоступні' : 'Джерело не підключене'}</p>
          </div>
        ))}
      </div>
      <details className="rounded border p-3">
        <summary>Підсумок наради — демонстрація структури</summary>
        <p>Загальна кількість пацієнтів / пацієнти в ПІТ: джерела не підключені.</p>
        <p>Температура / АТ / біль поза межами: правило не налаштоване.</p>
        <p>Інші ситуації уваги: клінічні дані не завантажуються.</p>
        <p>Контрольний час та остання успішна синхронізація: невідомі, не підміняються часом браузера.</p>
      </details>
      <details className="rounded border p-3">
        <summary>Спеціальні секції S2 — макет складу полів</summary>
        <dl className="space-y-3">
          {sections.map(([title, description]) => (
            <div key={title}><dt className="font-medium">{title}</dt><dd>{description}</dd></div>
          ))}
        </dl>
        <p>Це підказки складу полів, не заповнена медична документація чи призначення.</p>
      </details>
      <Dialog>
        <DialogTrigger render={<Button variant="outline" />}>Пам’ятка</DialogTrigger>
        <DialogContent mobileFullscreen className="max-h-[90dvh] overflow-auto sm:max-w-[90vw] md:max-w-[90vw]">
          <DialogTitle>Алгоритм передачі чергування лікарями</DialogTitle>
          <DialogDescription className="break-words">
            Оригінальний PNG; це не автоматичне призначення лікування.
            Версія ресурсу: SHA-256 8815b68baa203a285af356159a11d4052c02f370d443214d2e0e4248bb481741.
            Текстова альтернатива клінічним власником ще не погоджена.
          </DialogDescription>
          <label>Масштаб пам’ятки
            <input type="range" min={100} max={300} step={25} value={zoom}
              onChange={event => setZoom(Number(event.target.value))} />
            {zoom}%
          </label>
          <div className="max-h-[65dvh] overflow-auto border" tabIndex={0} aria-label="Прокручування пам’ятки">
            <img src="/handover/algorithm.png" alt="Оригінальний алгоритм передачі чергування лікарями; затверджена текстова альтернатива очікується"
              className="h-auto max-w-none" style={{ width: `${zoom}%` }} />
          </div>
        </DialogContent>
      </Dialog>
    </div>
  );
}
