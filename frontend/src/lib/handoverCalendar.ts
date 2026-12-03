const BLOCKED_LABELS: Record<string, string> = {
  NOT_MEMBER: 'Немає доступу до відділення',
  NOT_ASSIGNED: 'Підтверджує лише лікар або завідувач',
  WINDOW_CLOSED: 'Поза вікном дії (08:30–09:30)',
  AWAITING_OUTGOING: 'Спочатку підтвердіть здачу',
  ALREADY_CONFIRMED: 'Підтверджено',
  SAME_ACTOR_OTHER_SIDE: 'Ви вже підтвердили іншу сторону',
};

export function blockedReasonLabel(code: string): string {
  return BLOCKED_LABELS[code] ?? code;
}

function pad(value: number): string {
  return String(value).padStart(2, '0');
}

/** Pure calendar arithmetic on ISO dates; no device timezone shifts. */
export function addDaysIso(iso: string, days: number): string {
  const [year, month, day] = iso.split('-').map(Number);
  const shifted = new Date(Date.UTC(year, month - 1, day) + days * 86_400_000);
  return `${shifted.getUTCFullYear()}-${pad(shifted.getUTCMonth() + 1)}-${pad(shifted.getUTCDate())}`;
}

/** Today in the shift timezone, independent of the browser timezone. */
export function kyivToday(now: Date = new Date()): string {
  return new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Europe/Kyiv', year: 'numeric', month: '2-digit', day: '2-digit',
  }).format(now);
}

export function formatCalendarDay(iso: string): string {
  return new Intl.DateTimeFormat('uk-UA', {
    timeZone: 'UTC', weekday: 'short', day: '2-digit', month: 'short',
  }).format(new Date(`${iso}T12:00:00Z`));
}

export function formatKyivTime(value: string): string {
  return new Intl.DateTimeFormat('uk-UA', {
    timeZone: 'Europe/Kyiv', hour: '2-digit', minute: '2-digit',
  }).format(new Date(value));
}