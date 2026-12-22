import { useState, useEffect, useRef } from 'react';
import { Hospital, FileText, Wrench, Plus, Eye, EyeOff, ArrowRight, Asterisk, LockKeyhole, UserRound } from 'lucide-react';
import { Input } from '@/components/ui/input';
import { Button } from '@/components/ui/button';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Card } from '@/components/ui/card';
import { useAuth } from '../services/AuthContext';

const platformApps = [
  { icon: <Hospital className="size-5 text-info" />, label: 'Карта інтенсивної терапії' },
  { icon: <FileText className="size-5 text-success" />, label: 'Листок лікарських призначень' },
  { icon: <Wrench className="size-5 text-mint" />, label: 'Виробництво протезів' },
];

export default function LoginPage() {
  useEffect(() => { document.title = 'Вхід — Superhumans Lviv'; }, []);
  const { login } = useAuth();
  const [loginField, setLoginField] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState('');
  const formRef = useRef<HTMLFormElement>(null);

  const handleButtonClick = () => {
    formRef.current?.requestSubmit();
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');
    try {
      await login({ login: loginField, password });
      window.location.href = '/';
    } catch {
      setError('Невірний логін або пароль');
    }
  };

  return (
    <div className="login-screen flex min-h-dvh items-center justify-center bg-card">
      <Card className="login-frame fade-in-up w-full max-w-[1120px] gap-0 py-0 shadow-none ring-0 md:flex-row">
        <div className="login-intro">
          <img
            src="/superhumans.svg"
            alt="Superhumans"
            className="w-52 max-w-full md:w-64 dark:invert"
          />
          <div className="login-purpose">
            Веб додаток до <strong>Медичної інформаційної системи</strong>
          </div>

          <div className="mb-3 text-xs font-medium uppercase tracking-widest text-muted-foreground">
            Модулі платформи
          </div>
          <div className="flex flex-col gap-2">
            {platformApps.map((app) => (
              <div
                key={app.label}
                className="login-module"
              >
                {app.icon}
                <span className="text-sm font-medium">
                  {app.label}
                </span>
              </div>
            ))}
            <div className="login-module text-muted-foreground">
              <Plus className="size-5" />
              <span className="text-sm">
                Ще більше модулів
              </span>
            </div>
          </div>

        </div>

        <div className="login-form flex min-w-0 flex-1 flex-col justify-center">
          <Asterisk aria-hidden strokeWidth={4} className="-ml-2 mb-3 size-12 text-brand" />
          <h1 className="mb-3 font-brand text-4xl font-light leading-tight tracking-tight">
            Ласкаво <strong className="font-extrabold">просимо</strong>
          </h1>
          <div className="mb-7 text-base text-muted-foreground">
            Увійдіть, щоб продовжити роботу
          </div>

          {error && (
            <Alert variant="destructive" className="mb-2 rounded-xl">
              <AlertDescription>{error}</AlertDescription>
            </Alert>
          )}

          <form onSubmit={handleSubmit} ref={formRef} className="flex flex-col gap-4 [&_input]:h-11">
            <div className="relative">
              <label htmlFor="login" className="mb-1.5 block text-sm font-medium text-heading">Логін</label>
              <UserRound aria-hidden className="pointer-events-none absolute bottom-3 left-4 size-5 text-muted-foreground" />
              <Input
                id="login"
                className="pl-11"
                value={loginField}
                onChange={(e) => setLoginField(e.target.value)}
                required
              />
            </div>
            <div>
              <label htmlFor="password" className="mb-1.5 block text-sm font-medium text-heading">Пароль</label>
              <div className="relative">
                <LockKeyhole aria-hidden className="pointer-events-none absolute top-3 left-4 size-5 text-muted-foreground" />
                <Input
                  id="password"
                  type={showPassword ? 'text' : 'password'}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  className="pr-12 pl-11"
                  required
                />
                <Button
                  type="button"
                  variant="ghost"
                  size="icon"
                  className="absolute inset-y-0 right-1 my-auto"
                  aria-label={showPassword ? 'Приховати пароль' : 'Показати пароль'}
                  onClick={() => setShowPassword((p) => !p)}
                  tabIndex={-1}
                >
                  {showPassword ? <EyeOff className="size-4" /> : <Eye className="size-4" />}
                </Button>
              </div>
            </div>
            <Button
              type="submit"
              className="mt-2 h-12 w-full text-base"
              size="lg"
              onClick={handleButtonClick}
            >
              Увійти <ArrowRight aria-hidden className="size-5" />
            </Button>
          </form>
        </div>
      </Card>
    </div>
  );
}
