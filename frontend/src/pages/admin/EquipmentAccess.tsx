import { useEffect, useState } from 'react';
import { isAxiosError } from 'axios';
import client from '../../api/client';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';

const endpoint = '/equipment-checks/access';
const labels = {
  NONE: 'Без персонального доступу',
  WORKER: 'Працівник',
  MANAGER: 'Керівник напряму',
} as const;
type Level = keyof typeof labels;
type Member = { id: number; name: string; login: string; level: Level; revision: number };

export default function EquipmentAccess() {
  const [members, setMembers] = useState<Member[]>([]);
  const [query, setQuery] = useState('');
  const [selected, setSelected] = useState<number | null>(null);
  const [level, setLevel] = useState<Level>('NONE');
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);
  const [loading, setLoading] = useState(true);
  const [reload, setReload] = useState(0);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError('');
    client.get<Member[]>(endpoint)
      .then(({ data }) => {
        if (active) setMembers(data);
      })
      .catch(() => {
        if (active) {
          setMembers([]);
          setError('Не вдалося завантажити працівників.');
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [reload]);

  const member = members.find((entry) => entry.id === selected);
  const term = query.trim().toLocaleLowerCase('uk');
  const visible = members.filter((entry) =>
    `${entry.name} ${entry.login}`.toLocaleLowerCase('uk').includes(term));

  async function save() {
    if (!member || saving || member.level === level) return;
    setSaving(true);
    setError('');
    try {
      await client.put(`${endpoint}/${member.id}`, { level, revision: member.revision });
      setMessage(`Доступ збережено для ${member.name}. Ревізія оновлена.`);
      setReload((value) => value + 1);
    } catch (err) {
      if (isAxiosError(err) && err.response?.status === 409) {
        setMessage('Запис змінився іншим користувачем. Оберіть працівника повторно.');
        setSelected(null);
        setLevel('NONE');
        setReload((value) => value + 1);
      } else if (isAxiosError(err) && err.response?.status === 400) {
        setMessage('Некоректний рівень або ревізія доступу.');
      } else {
        setMessage('Не вдалося зберегти доступ. Оновіть список.');
      }
    } finally {
      setSaving(false);
    }
  }

  return (
    <section className="grid gap-3 rounded-xl border bg-card p-4 shadow-sm">
      <div>
        <h2 className="font-rubik text-base font-medium">Доступ до обладнання</h2>
        <p className="mt-1 text-sm text-muted-foreground">
          Працівник заповнює чек-листи. Керівник напряму також переглядає журнал і звіти,
          виправляє записи та керує обладнанням і сповіщеннями.
        </p>
        <p className="mt-1 text-sm text-muted-foreground">
          Персональний доступ доповнює права основної ролі. Після зміни попросіть
          працівника повторно увійти.
        </p>
      </div>

      {error && (
        <Alert variant="destructive">
          <AlertDescription className="flex flex-wrap items-center gap-2">
            {error}
            <Button size="sm" variant="outline" onClick={() => setReload((value) => value + 1)}>
              Спробувати ще
            </Button>
          </AlertDescription>
        </Alert>
      )}

      <div className="grid gap-1">
        <Label htmlFor="equipment-access-search">Знайти працівника</Label>
        <Input
          id="equipment-access-search"
          type="search"
          placeholder="ПІБ або логін"
          value={query}
          disabled={saving}
          onChange={(event) => {
            setQuery(event.target.value);
            setSelected(null);
            setMessage('');
          }}
        />
      </div>

      <div className="grid gap-1">
        <Label htmlFor="equipment-access-member">Працівник SuperCare</Label>
        <select
          id="equipment-access-member"
          className="min-h-11 w-full max-w-full rounded border bg-background p-2"
          disabled={loading || saving}
          value={selected ?? ''}
          onChange={(event) => {
            const next = members.find((entry) => entry.id === Number(event.target.value));
            setSelected(next?.id ?? null);
            setLevel(next?.level ?? 'NONE');
            setMessage('');
          }}
        >
          <option value="">{loading ? 'Завантаження…' : 'Оберіть працівника'}</option>
          {visible.map((entry) => (
            <option value={entry.id} key={entry.id}>
              {entry.name} ({entry.login}) · {labels[entry.level]}
            </option>
          ))}
        </select>
      </div>

      {!loading && !visible.length && !error && (
        <p className="text-sm text-muted-foreground">Працівників не знайдено.</p>
      )}

      {member && (
        <div className="grid gap-1">
          <Label htmlFor="equipment-access-level">Персональний доступ</Label>
          <select
            id="equipment-access-level"
            className="min-h-11 w-full max-w-full rounded border bg-background p-2"
            disabled={saving}
            value={level}
            onChange={(event) => {
              setLevel(event.target.value as Level);
              setMessage('');
            }}
          >
            {(Object.keys(labels) as Level[]).map((key) => (
              <option value={key} key={key}>{labels[key]}</option>
            ))}
          </select>
          <p className="text-xs text-muted-foreground">Поточна ревізія: {member.revision}</p>
        </div>
      )}

      <div className="flex flex-wrap gap-2">
        <Button
          disabled={!member || loading || saving || member.level === level}
          onClick={() => void save()}
        >
          {saving ? 'Збереження…' : 'Зберегти доступ'}
        </Button>
        <Button
          variant="outline"
          disabled={loading || saving}
          onClick={() => {
            setSelected(null);
            setLevel('NONE');
            setMessage('');
            setReload((value) => value + 1);
          }}
        >
          Оновити список
        </Button>
      </div>

      {message && <p role="status" className="text-sm">{message}</p>}
    </section>
  );
}