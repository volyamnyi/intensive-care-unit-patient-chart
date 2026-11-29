import { ShieldCheck, TriangleAlert } from 'lucide-react';
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert';
import { Badge } from '@/components/ui/badge';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import type { PpeScreenPlan } from '@/prosthetics/ppeScreen';

/**
 * Самостійний екран «Засоби індивідуального захисту» перед кроком візарда
 * (процеси верхньої кінцівки `TP-UL-01` / `TP-UL-02`).
 *
 * На відміну від `PpeNoticeBanner` (інформаційний банер ВСЕРЕДИНІ кроку для
 * нижньої кінцівки) цей екран замінює картку кроку повністю: жодного
 * «КРОК N», типу кроку, нормативу чи полів кроку. Єдина дія — кнопка
 * «Готово» у нижній панелі візарда, яка підтверджує ЗІЗ і відкриває крок.
 *
 * Чекбоксів тут немає за задумом: підтвердження — це натискання кнопки.
 */
export default function PpeScreen({
  plan,
  stepName,
}: {
  plan: PpeScreenPlan;
  stepName?: string;
}) {
  return (
    <Card data-testid="ppe-screen">
      <CardHeader>
        <div className="flex flex-wrap items-center gap-2">
          <Badge className="border-transparent bg-accent text-accent-foreground">
            <ShieldCheck className="size-3.5" aria-hidden="true" />
            Обов&apos;язково
          </Badge>
        </div>
        <CardTitle className="mt-2 font-display text-2xl">{plan.title}</CardTitle>
        <CardDescription>
          {stepName
            ? `Крок «${stepName}» розпочнеться після підтвердження засобів індивідуального захисту.`
            : 'Крок розпочнеться після підтвердження засобів індивідуального захисту.'}
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-5">
        <Alert variant="warning">
          <TriangleAlert className="size-4" aria-hidden="true" />
          <AlertTitle>{plan.title}</AlertTitle>
          <AlertDescription>
            <p className="font-medium text-card-foreground">{plan.text}</p>
          </AlertDescription>
        </Alert>

        {plan.images.length > 0 && (
          <div className="flex flex-wrap items-start justify-center gap-4">
            {plan.images.map((image) => (
              <figure
                key={image.src}
                className="flex flex-col items-center rounded-xl border-2 border-primary/20 bg-primary/5 p-4"
              >
                <img
                  src={image.src}
                  alt={image.alt}
                  loading="lazy"
                  className="h-48 w-auto rounded-lg object-contain md:h-64"
                />
                <figcaption className="mt-2 max-w-56 text-center text-xs text-muted-foreground">
                  {image.caption}
                </figcaption>
              </figure>
            ))}
          </div>
        )}

        {plan.items.length > 0 && (
          <div className="rounded-md border bg-muted/40 p-4">
            <p className="text-sm font-medium">Використайте:</p>
            <ul className="mt-2 space-y-1.5">
              {plan.items.map((item) => (
                <li key={item} className="flex items-start gap-2 text-sm">
                  <ShieldCheck
                    className="mt-0.5 size-4 shrink-0 text-accent"
                    aria-hidden="true"
                  />
                  <span>{item}</span>
                </li>
              ))}
            </ul>
          </div>
        )}
      </CardContent>
    </Card>
  );
}