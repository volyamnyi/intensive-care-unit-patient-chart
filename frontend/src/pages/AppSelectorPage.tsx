import { useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import { FileText, Hospital, Shield, Wrench, ArrowDownRight, ClipboardCheck } from 'lucide-react';
import { Card, CardContent, CardTitle, CardDescription } from '@/components/ui/card';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { useAuth } from '../services/AuthContext';
import { equipmentCapabilities } from '../equipment/access';

const cards = [
  {
    app: 'icu' as const,
    title: 'Карта інтенсивної терапії',
    subtitle: 'Відділення анестезіології та інтенсивної терапії',
    icon: <Hospital className="size-6" />,
    color: '#1976d2',
    path: '/icu/doctor',
    permission: 'MODULE_ICU_ACCESS',
  },
  {
    app: 'prescriptions' as const,
    title: 'Листок лікарських призначень',
    subtitle: 'Форма 003-4/о — медикаментозні призначення',
    icon: <FileText className="size-6" />,
    color: '#2e7d32',
    path: '/prescriptions/doctor',
    permission: 'MODULE_MEDICATION_ACCESS',
  },
  {
    app: 'prosthetics' as const,
    title: 'Виробництво протезів',
    subtitle: 'Технологічні процеси протезування',
    icon: <Wrench className="size-6" />,
    color: '#059669',
    path: '/prosthetics',
    permission: 'MODULE_PROSTHETICS_ACCESS',
  },
];

export default function AppSelectorPage() {
  const { user, selectApp, hasRole, hasPermission } = useAuth();
  const navigate = useNavigate();
  useEffect(() => { document.title = 'Вибір додатку — Superhumans Lviv'; }, []);

  const handleSelect = (card: (typeof cards)[0]) => {
    selectApp(card.app);
    let target = card.path;
    if (target === '/icu/doctor' && hasRole('NURSE')) {
      target = '/icu/nurse';
    }
    if (target === '/prescriptions/doctor' && hasRole('NURSE')) {
      target = '/prescriptions/nurse';
    }
    navigate(target, { replace: true });
  };

  const visibleCards = cards.filter((card) => hasPermission(card.permission));
  const showAdminCard = hasPermission('MODULE_ADMIN_ACCESS');
  const showEquipment = equipmentCapabilities(hasRole, hasPermission).visible;
  const hasNoModules = !showEquipment && visibleCards.length === 0 && !showAdminCard;

  return (
    <div className="module-directory mx-auto w-full py-4 sm:py-8">
      <h1 className="mb-2 font-brand text-4xl font-light tracking-tight sm:text-5xl">
        <strong className="font-extrabold">Superhumans</strong> Lviv
      </h1>
      <p className="mb-7 wrap-anywhere text-muted-foreground">
        {`Вітаємо, ${user?.fullName ?? ''}`}
      </p>
      <h2 className="mb-5 font-brand text-xl font-semibold">
        Оберіть додаток для роботи
      </h2>
      <div className="grid gap-3">
        {visibleCards.map((card) => (
          <Card key={card.app} className="module-card cursor-pointer py-0" onClick={() => handleSelect(card)}>
            <CardContent className="module-item">
              <div className="module-icon" style={{ color: card.color }}>{card.icon}</div>
              <CardTitle className="font-brand text-base font-bold">{card.title}</CardTitle>
              <CardDescription>{card.subtitle}</CardDescription>
              <ArrowDownRight aria-hidden className="module-arrow" />
            </CardContent>
          </Card>
        ))}
        {showEquipment && (
          <Card className="module-card cursor-pointer py-0" onClick={() => navigate('/equipment-checks')}>
            <CardContent className="module-item">
              <div className="module-icon" style={{ color: '#0f766e' }}>
                <ClipboardCheck className="size-6" />
              </div>
              <CardTitle className="font-brand text-base font-bold">Перевірка обладнання</CardTitle>
              <CardDescription>Центр реабілітації</CardDescription>
              <ArrowDownRight aria-hidden className="module-arrow" />
            </CardContent>
          </Card>
        )}
        {showAdminCard && (
          <Card className="module-card cursor-pointer py-0" onClick={() => navigate('/admin', { replace: true })}>
            <CardContent className="module-item">
              <div className="module-icon" style={{ color: '#7b1fa2' }}>
                <Shield className="size-6" />
              </div>
              <CardTitle className="font-brand text-base font-bold">Адміністративна панель</CardTitle>
              <CardDescription>Керування доступом, аудит, налаштування</CardDescription>
              <ArrowDownRight aria-hidden className="module-arrow" />
            </CardContent>
          </Card>
        )}
      </div>
      {hasNoModules && (
        <Alert className="mt-4 max-w-[700px]">
          <AlertDescription>
            Ваш обліковий запис не має доступу до жодного модуля. Зверніться до адміністратора для надання прав.
          </AlertDescription>
        </Alert>
      )}
    </div>
  );
}
