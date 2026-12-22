import { useState, useMemo } from 'react';
import { NavLink } from 'react-router-dom';
import { useAuth } from '../../services/AuthContext';
import { useIsMobile } from '../../hooks/useMediaQuery';
import { Button } from '@/components/ui/button';
import { cn } from '@/lib/utils';
import {
  ChevronLeft, ChevronRight,
  Hospital, ClipboardList, LayoutGrid, Wrench, Activity, CalendarCheck2,
} from 'lucide-react';

export interface NavItem {
  label: string;
  to: string;
  icon: React.ReactNode;
}

/** Media query for the tablet band (640–1024px) where the rail should default to icons. */
export const TABLET_RAIL_QUERY = '(min-width:640px) and (max-width:1023.98px)';

/**
 * Permission-aware navigation items, shared between the desktop
 * {@link AppSidebar}, the mobile Sheet and any other surface that needs to
 * render the same links without duplicating the permission logic.
 */
export function useNavItems() {
  const { user, hasPermission } = useAuth();
  return useMemo<NavItem[]>(() => {
    const prefix = user?.role === 'NURSE' ? '/icu/nurse' : '/icu/doctor';
    const rxPrefix = user?.role === 'NURSE' ? '/prescriptions/nurse' : '/prescriptions/doctor';
    const shiftHandoverRoles = ['DOCTOR', 'HEAD_OF_DEPARTMENT', 'ADMINISTRATOR'];
    const shiftHandoverTo = '/shift-handover';
    const canOpenHandover = shiftHandoverRoles.includes(user?.role ?? '')
      || (user?.role !== 'NURSE' && hasPermission('MODULE_HANDOVER_ACCESS'));
    return [
      ...(canOpenHandover
        ? [{ label: 'Передача зміни', to: shiftHandoverTo, icon: <CalendarCheck2 className="size-5" /> }]
        : []),
      ...(hasPermission('MODULE_ICU_ACCESS')
        ? [{ label: 'Карта інтенсивної терапії', to: prefix, icon: <Hospital className="size-5" /> }]
        : []),
      ...(hasPermission('MODULE_MEDICATION_ACCESS')
        ? [{ label: 'Листок лікарських призначень', to: rxPrefix, icon: <ClipboardList className="size-5" /> }]
        : []),
      ...(hasPermission('MODULE_PROSTHETICS_ACCESS')
        ? [{ label: 'Виробництво протезів', to: '/prosthetics', icon: <Wrench className="size-5" /> }]
        : []),
      ...(hasPermission('PROSTHETICS_PRODUCTION_VIEW')
        ? [{ label: 'Моніторинг виробництва', to: '/prosthetics/production', icon: <Activity className="size-5" /> }]
        : []),
      { label: 'Модулі', to: '/select', icon: <LayoutGrid className="size-5" /> },
    ];
  }, [user?.role, hasPermission]);
}

interface AppNavListProps {
  collapsed?: boolean;
  onNavigate?: () => void;
}

/**
 * The actual list of NavLink items.
 * Renders standalone — used inside the desktop rail, the mobile Sheet, and tests.
 */
export function AppNavList({ collapsed = false, onNavigate }: AppNavListProps) {
  const navItems = useNavItems();
  const items = useMemo(
    () =>
      navItems.map(item => (
        <NavLink
          key={item.to}
          to={item.to}
          end={item.to === '/select'}
          onClick={onNavigate}
          className={({ isActive }) => cn(
            'flex min-h-11 items-center gap-3 leading-snug rounded-lg px-2.5 py-2 [&_svg]:shrink-0 text-sm transition-colors active:translate-y-px',
            'hover:bg-accent hover:text-accent-foreground',
            isActive ? 'bg-selection text-foreground font-semibold inset-shadow-[3px_0_var(--color-primary)]' : 'text-muted-foreground',
            collapsed && 'justify-center px-1',
          )}
          title={collapsed ? item.label : undefined}
        >
          {item.icon}
          {!collapsed && <span>{item.label}</span>}
        </NavLink>
      )),
    [navItems, collapsed, onNavigate],
  );
  return (
    <nav className="app-nav flex flex-col gap-1 p-2 pt-4 flex-1 overflow-y-auto" aria-label="Головна навігація">
      {items}
    </nav>
  );
}

export default function AppSidebar() {
  const { user } = useAuth();
  const isMobile = useIsMobile();

  // Default collapsed state: icons-only on tablet, expanded on desktop (restored from localStorage).
  const [collapsed, setCollapsed] = useState<boolean>(() => {
    if (typeof window === 'undefined') return false;
    try {
      if (window.matchMedia(TABLET_RAIL_QUERY).matches) return true;
      return localStorage.getItem('app-sidebar-collapsed') === 'true';
    } catch {
      return false;
    }
  });

  const toggle = () => {
    const next = !collapsed;
    setCollapsed(next);
    try { localStorage.setItem('app-sidebar-collapsed', String(next)); } catch {}
  };

  // On the mobile band the entire rail is unmounted — navigation is provided
  // by the hamburger + Sheet in GlobalLayout.
  if (isMobile) return null;

  return (
    <aside
      className={cn(
        'sticky top-0 h-dvh flex flex-col border-r bg-card transition-all duration-200 shrink-0',
        collapsed ? 'w-[60px]' : 'w-[220px]',
      )}
      aria-label="Бічна панель"
    >
      <div className="flex items-center justify-between h-16 shrink-0 p-2 border-b">
        {!collapsed && (
          <span className="font-rubik text-xs tracking-widest uppercase text-muted-foreground font-medium px-2">Навігація</span>
        )}
        <Button
          variant="ghost"
          size="icon"
          className="ml-auto shrink-0"
          onClick={toggle}
          aria-label={collapsed ? 'Розгорнути меню' : 'Згорнути меню'}
        >
          {collapsed ? <ChevronRight className="size-4" /> : <ChevronLeft className="size-4" />}
        </Button>
      </div>

      <AppNavList collapsed={collapsed} />

      <div className="p-2 border-t text-center">
        {!collapsed && user && (
          <p className="text-xs text-heading wrap-anywhere">
            {user.fullName}
          </p>
        )}
      </div>
    </aside>
  );
}
