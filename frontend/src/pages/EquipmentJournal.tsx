import { useEffect, useMemo, useState } from 'react';
import { flushSync } from 'react-dom';
import client from '../api/client';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import {
  EquipmentSheetError,
  groupJournal,
  parseHistoryResponse,
  selectedSheet,
  type EquipmentCheckKind,
  type EquipmentSheet,
} from '../equipment/checkSheet';
import EquipmentPrintSheet from './EquipmentPrintSheet';
import EquipmentCorrection from './EquipmentCorrection';
import './equipment-checks.css';

type Failure = '' | 'load' | 'format';
type PrintRequest = { all: boolean; id: string | null };

/**
 * Synchronizes the print DOM before `window.print()`: the print set must be
 * committed, both provided PNGs decoded and the fonts ready. A failed image
 * aborts the print instead of producing a half-empty form.
 */
async function waitForPrintAssets(): Promise<void> {
  if (document.fonts?.ready) {
    await document.fonts.ready;
  }
  const images = Array.from(
    document.querySelectorAll<HTMLImageElement>('.equipment-print-set img'),
  );
  await Promise.all(
    images.map(async (image) => {
      if (typeof image.decode === 'function') {
        await image.decode();
        return;
      }
      if (image.complete) {
        if (image.naturalWidth === 0) {
          throw new Error('image failed');
        }
        return;
      }
      await new Promise<void>((resolve, reject) => {
        image.addEventListener('load', () => resolve(), { once: true });
        image.addEventListener('error', () => reject(new Error('image failed')), {
          once: true,
        });
      });
    }),
  );
}

function todayKyiv(): string {
  return new Date().toLocaleDateString('sv-SE', { timeZone: 'Europe/Kyiv' });
}

function kindLabel(kind: EquipmentCheckKind): string {
  return kind === 'weekly' ? 'Планова' : 'Позапланова';
}

/**
 * Journal for #528. The selected sheet is identified by UUID and revision is
 * exposed in the DOM (`data-check-id`, `data-revision`) so the print (#529) and
 * correction (#530) flows can reuse the same selection without re-parsing.
 */
export default function EquipmentJournal({ canCorrect = false }: { canCorrect?: boolean }) {
  const [from, setFrom] = useState(todayKyiv);
  const [to, setTo] = useState(todayKyiv);
  const [reloadToken, setReloadToken] = useState(0);
  const [sheets, setSheets] = useState<EquipmentSheet[]>([]);
  const [loading, setLoading] = useState(true);
  const [failure, setFailure] = useState<Failure>('');
  const [expanded, setExpanded] = useState<string | null>(null);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [printRequest, setPrintRequest] = useState<PrintRequest | null>(null);
  const [printBusy, setPrintBusy] = useState(false);
  const [printError, setPrintError] = useState('');
  const [notice, setNotice] = useState('');
  const invalid = !from || !to || from > to;

  // Changing the period resets the room selection, as required by #528, and
  // any pending print scope so a stale set can never be printed.
  useEffect(() => {
    setExpanded(null);
    setSelectedId(null);
    setPrintRequest(null);
    setPrintError('');
    setNotice('');
  }, [from, to]);

  useEffect(() => {
    if (invalid) {
      setSheets([]);
      setFailure('');
      setLoading(false);
      return;
    }
    let active = true;
    const load = async () => {
      setLoading(true);
      setFailure('');
      try {
        const response = await client.get('/equipment-checks', { params: { from, to } });
        if (!active) return;
        setSheets(parseHistoryResponse(response.data));
      } catch (error) {
        if (!active) return;
        setSheets([]);
        setFailure(error instanceof EquipmentSheetError ? 'format' : 'load');
      } finally {
        if (active) setLoading(false);
      }
    };
    void load();
    return () => {
      active = false;
    };
  }, [from, invalid, reloadToken, to]);

  useEffect(() => {
    const clear = () => setPrintRequest(null);
    window.addEventListener('afterprint', clear);
    return () => window.removeEventListener('afterprint', clear);
  }, []);

  const groups = useMemo(() => groupJournal(sheets), [sheets]);
  const printableSheets = printRequest
    ? printRequest.all
      ? sheets
      : sheets.filter((sheet) => sheet.id === printRequest.id)
    : [];

  function reload(message?: string) {
    setNotice(message ?? '');
    setReloadToken((value) => value + 1);
  }

  async function printScope(request: PrintRequest) {
    if (loading || invalid || printBusy) return;
    const targets = request.all ? sheets : sheets.filter((sheet) => sheet.id === request.id);
    if (targets.length === 0) return;
    setPrintBusy(true);
    setPrintError('');
    try {
      flushSync(() => setPrintRequest(request));
      await waitForPrintAssets();
      window.print();
    } catch {
      setPrintRequest(null);
      setPrintError(
        'Не вдалося підготувати друк: зображення або шрифти форми не завантажилися.',
      );
    } finally {
      setPrintBusy(false);
    }
  }

  return (
    <section className="equipment-journal" aria-labelledby="equipment-journal-title">
      <h2 id="equipment-journal-title">Журнал перевірок</h2>
      <div className="eq-filters">
        <label>
          Від
          <input
            type="date"
            value={from}
            aria-invalid={invalid || undefined}
            onChange={(event) => setFrom(event.target.value)}
          />
        </label>
        <label>
          До
          <input
            type="date"
            value={to}
            min={from}
            aria-invalid={invalid || undefined}
            onChange={(event) => setTo(event.target.value)}
          />
        </label>
        <Button
          type="button"
          size="sm"
          variant="outline"
          disabled={loading || invalid}
          onClick={() => reload()}
        >
          Оновити
        </Button>
        <Button
          type="button"
          size="sm"
          variant="outline"
          disabled={loading || invalid || sheets.length === 0 || printBusy}
          onClick={() => void printScope({ all: true, id: null })}
        >
          Друкувати за період
        </Button>
      </div>

      {printError && (
        <Alert variant="destructive">
          <AlertDescription>{printError}</AlertDescription>
        </Alert>
      )}

      {notice && <p role="status">{notice}</p>}

      {invalid ? (
        <p role="status">
          Перевірте період: обидві дати обов’язкові, дата «Від» не може бути пізніше дати «До».
        </p>
      ) : loading ? (
        <p role="status">Завантаження журналу…</p>
      ) : failure ? (
        <Alert variant="destructive">
          <AlertDescription className="flex flex-wrap items-center gap-2">
            {failure === 'format'
              ? 'Отримано некоректні дані журналу.'
              : 'Не вдалося завантажити журнал.'}
            <Button
              type="button"
              size="sm"
              variant="outline"
              onClick={() => reload()}
            >
              Спробувати ще раз
            </Button>
          </AlertDescription>
        </Alert>
      ) : groups.length === 0 ? (
        <p>За обраний період перевірок немає.</p>
      ) : (
        groups.map((group, groupIndex) => {
          const open = expanded === group.location;
          const current = open ? selectedSheet(group.sheets, selectedId) : null;
          const panelId = `equipment-journal-panel-${groupIndex}`;
          return (
            <section className="eq-journal-room" key={group.location}>
              <button
                className="eq-room-toggle"
                type="button"
                aria-expanded={open}
                aria-controls={panelId}
                onClick={() => {
                  setExpanded(open ? null : group.location);
                  setSelectedId(null);
                }}
              >
                <strong>{group.location}</strong>
                <span>
                  Перевірок: {group.sheets.length}{' '}
                  <b aria-hidden="true">{open ? '▴' : '▾'}</b>
                </span>
              </button>
              {open && current && (
                <div className="eq-room-content" id={panelId}>
                  {group.sheets.length > 1 && (
                    <label>
                      Перевірка
                      <select
                        value={current.id}
                        onChange={(event) => setSelectedId(event.target.value)}
                      >
                        {group.sheets.map((sheet) => (
                          <option key={sheet.id} value={sheet.id}>
                            {sheet.time} · {kindLabel(sheet.kind)} · {sheet.inspector}
                          </option>
                        ))}
                      </select>
                    </label>
                  )}
                  <article
                    aria-labelledby={`${panelId}-title`}
                    data-check-id={current.id}
                    data-revision={current.revision}
                  >
                    <small>Форма ЗП-СОП-14-14/05</small>
                    <h2 id={`${panelId}-title`}>
                      Чек-лист належного функціонування медичного обладнання
                    </h2>
                    <p>Відділення «Центр реабілітації» · {current.location}</p>
                    <p>
                      {current.time} · {kindLabel(current.kind)} перевірка
                      {current.revision > 0 ? ` · Редакція ${current.revision}` : ''}
                    </p>
                    <table>
                      <thead>
                        <tr>
                          <th>№</th>
                          <th>Назва медичного обладнання</th>
                          <th>Так</th>
                          <th>Ні</th>
                        </tr>
                      </thead>
                      <tbody>
                        {current.items.map((item, index) => (
                          <tr key={item.id}>
                            <td>{index + 1}</td>
                            <td>
                              {item.name}
                              {item.note && <div className="eq-history-note">{item.note}</div>}
                            </td>
                            <td>{item.ok ? '✓' : ''}</td>
                            <td>{item.ok ? '' : '✓'}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                    <p className="eq-signature">
                      <span>Перевірку здійснив/ла: {current.inspector}</span>
                      <span>Підпис ______________</span>
                    </p>
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      disabled={printBusy}
                      onClick={() => void printScope({ all: false, id: current.id })}
                    >
                      {current.revision > 0
                        ? 'Друкувати виправлений лист'
                        : 'Друкувати цей лист'}
                    </Button>
                    <EquipmentCorrection
                      sheet={current}
                      canEdit={canCorrect}
                      onReload={reload}
                    />
                  </article>
                </div>
              )}
            </section>
          );
        })
      )}

      {printableSheets.length > 0 && (
        <div className="equipment-print-set">
          {printableSheets.map((sheet) => (
            <EquipmentPrintSheet key={sheet.id} sheet={sheet} />
          ))}
        </div>
      )}
    </section>
  );
}