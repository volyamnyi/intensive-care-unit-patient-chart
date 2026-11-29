import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ArrowRight, Handshake } from 'lucide-react';
import { shiftHandoverApi, type HandoverPrescriptionListStrip } from '@/api/shiftHandover';
import { Badge } from '@/components/ui/badge';
import { NOT_KNOWN, handoverStatusLabel } from '@/lib/handoverLabels';

function formatDate(value: string | null): string {
  if (!value) return NOT_KNOWN;
  const date = new Date(`${value}T00:00:00`);
  return Number.isNaN(date.getTime()) ? value : date.toLocaleDateString('uk-UA');
}

/**
 * Compact, non-blocking mirror of the shift-handover module on the prescription list screen.
 *
 * The list stays the single working surface; the module stays the place where the handover is
 * prepared, submitted and accepted. Any failure (module disabled, 403 for a nurse, missing
 * mapping) hides the strip instead of blocking the clinical screen.
 */
export function HandoverStrip({ listId, enabled = true }: { listId: string; enabled?: boolean }) {
  const [strip, setStrip] = useState<HandoverPrescriptionListStrip | null>(null);

  useEffect(() => {
    if (!enabled || !listId) {
      setStrip(null);
      return undefined;
    }
    let active = true;
    shiftHandoverApi.prescriptionListStrip(listId)
      .then(value => { if (active) setStrip(value); })
      .catch(() => { if (active) setStrip(null); });
    return () => { active = false; };
  }, [listId, enabled]);

  if (!strip) return null;

  const href = `/shift-handover?department=${encodeURIComponent(strip.departmentId)}`;
  const linkLabel = strip.handoverId ? 'Відкрити передачу' : 'Відкрити модуль передачі';

  return (
    <section
      aria-label="Передача зміни"
      data-testid="handover-strip"
      className="mb-3 flex flex-wrap items-center gap-x-3 gap-y-1 rounded-lg border bg-muted/40 px-3 py-2 text-sm"
    >
      <Handshake aria-hidden="true" className="size-4 shrink-0 text-muted-foreground" />
      <span className="font-medium">Передача зміни · {strip.departmentName}</span>
      {strip.handoverId ? (
        <>
          <Badge variant="secondary">{handoverStatusLabel(strip.status)}</Badge>
          <span>зміна {formatDate(strip.incomingDate)}</span>
          <span className="text-muted-foreground">
            Здає: {strip.outgoingDoctor ?? NOT_KNOWN} · Приймає: {strip.incomingDoctor ?? NOT_KNOWN}
          </span>
          {strip.handovers > 1 && (
            <span className="text-muted-foreground">Передач із цим листком: {strip.handovers}</span>
          )}
        </>
      ) : (
        <span className="text-muted-foreground">
          Листок ще не включено до жодної передачі. Передача готується в модулі.
        </span>
      )}
      <Link to={href} className="ml-auto inline-flex items-center gap-1 font-medium text-primary underline-offset-4 hover:underline">
        {linkLabel}
        <ArrowRight aria-hidden="true" className="size-3.5" />
      </Link>
    </section>
  );
}
