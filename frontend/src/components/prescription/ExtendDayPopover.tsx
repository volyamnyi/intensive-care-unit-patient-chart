import { useState } from 'react';
import { Button } from '@/components/ui/button';
import { Popover, PopoverContent, PopoverPortal, PopoverPositioner, PopoverTitle, PopoverTrigger } from '@/components/ui/popover';
import { formatDay, plusDays } from './prescriptionDateMeta';

interface Props {
  medicine: string;
  end: string;
  remaining: number;
  disabled: boolean;
  onExtend: (count: number) => void;
}

export default function ExtendDayPopover({ medicine, end, remaining, disabled, onExtend }: Props) {
  const [open, setOpen] = useState(false);
  const [count, setCount] = useState(1);
  return (
    <Popover open={open} onOpenChange={value => {
      if (value) setCount(1);
      setOpen(value);
    }}>
      <PopoverTrigger render={<Button variant="outline" size="sm" />} disabled={disabled}>
        Продовжити…
      </PopoverTrigger>
      <PopoverPortal>
        <PopoverPositioner align="start" className="z-50">
          <PopoverContent className="w-72 max-w-[90vw] space-y-3 p-3">
            <PopoverTitle className="break-words">{medicine}</PopoverTitle>
            <div className="flex gap-2">
              {[1, 3, 7].map(n => (
                <Button key={n} className="flex-1" variant={n === count ? 'default' : 'outline'}
                  disabled={n > remaining} aria-pressed={n === count} onClick={() => setCount(n)}>
                  +{n}
                </Button>
              ))}
            </div>
            <p>З {formatDay(plusDays(end, 1))} до {formatDay(plusDays(end, count))} включно</p>
            <p className="text-xs text-muted-foreground">Дози потрібно запланувати окремо.</p>
            <div className="flex justify-end gap-2">
              <Button variant="ghost" onClick={() => setOpen(false)}>Скасувати</Button>
              <Button disabled={disabled || count > remaining} onClick={() => {
                setOpen(false);
                onExtend(count);
              }}>
                Додати {count} {count === 1 ? 'день' : count === 3 ? 'дні' : 'днів'}
              </Button>
            </div>
          </PopoverContent>
        </PopoverPositioner>
      </PopoverPortal>
    </Popover>
  );
}
