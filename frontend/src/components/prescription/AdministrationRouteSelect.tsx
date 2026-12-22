import { forwardRef } from 'react';
import { administrationRoutes } from './administrationRoutes';

interface Props {
  value: string;
  onChange: (method: string) => void;
  disabled?: boolean;
}

export const AdministrationRouteSelect = forwardRef<HTMLSelectElement, Props>(
  function AdministrationRouteSelect({ value, onChange, disabled }, ref) {
    return (
      <select
        ref={ref}
        disabled={disabled}
        aria-label="Спосіб"
        required
        value={value}
        onChange={e => onChange(e.target.value)}
        className="min-h-11 w-60 max-w-full rounded-md border border-control bg-card px-2 text-sm focus-visible:ring-2 focus-visible:ring-ring"
      >
        <option value="" disabled>Спосіб *</option>
        {administrationRoutes.map(route => (
          <option key={route.code} value={route.name_uk}>{route.name_uk}</option>
        ))}
      </select>
    );
  },
);
