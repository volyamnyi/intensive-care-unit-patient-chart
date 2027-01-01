import { Archive } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { Button } from '@/components/ui/button';

export default function ArchiveButton({ patientId }: { patientId?: number }) {
  const navigate = useNavigate();
  if (patientId !== undefined && (!Number.isSafeInteger(patientId) || patientId <= 0)) return null;
  return (
    <Button variant="outline" className={patientId ? 'mb-2 w-full' : undefined}
      onClick={() => navigate('/prescriptions/archive' + (patientId ? '?patientId=' + patientId : ''))}>
      <Archive className="size-4" />
      {patientId ? 'Архів листків пацієнта' : 'Архів листків призначень'}
    </Button>
  );
}
