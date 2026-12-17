'use client';

import Link from 'next/link';
import { usePathname, useRouter } from 'next/navigation';
import { useEffect, useRef, useState, type ComponentType, type ReactNode } from 'react';
import { cn, focusRing } from '@/components/ui/cn';
import { IconChevronDown, IconClose, IconMenu } from '@/components/ui/icons';
import { Menu } from '@/components/ui/menu';
import { useToast } from '@/components/ui/toast';
import { initials } from '@/lib/format';
import { SubscriptionBanner } from '@/components/psy/subscription-banner';
import { PSY_NAV } from './psy/nav';
import { usePendingRequestsCount } from '@/hooks/use-pending-requests';
import { panelApi } from '@/lib/panel-api';
import { errorMessage } from '@/lib/http';
import { PsyBrand } from './brand';
import { usePanel } from './panel-context';

export const PANEL_BASE = '/painel';

interface NavItem {
  href: string;
  label: string;
  icon: ComponentType<{ className?: string }>;
  badge?: number;
  badgeLabel?: string;
}

function useNavItems(): NavItem[] {
  const pathname = usePathname();
  const pending = usePendingRequestsCount(true, pathname);
  return PSY_NAV.map((item) =>
    item.href === '/painel/pedidos' && pending > 0
      ? { ...item, badge: pending, badgeLabel: `${pending} pedidos aguardando` }
      : item,
  );
}

function isActive(pathname: string, href: string) {
  if (href === PANEL_BASE) return pathname === PANEL_BASE;
  return pathname === href || pathname.startsWith(`${href}/`);
}

function NavList({ onNavigate }: { onNavigate?: () => void }) {
  const pathname = usePathname();
  const items = useNavItems();
  return (
    <ul className="flex flex-col gap-0.5">
      {items.map((item) => {
        const active = isActive(pathname, item.href);
        const Icon = item.icon;
        return (
          <li key={item.href}>
            <Link
              href={item.href}
              onClick={onNavigate}
              aria-current={active ? 'page' : undefined}
              className={cn(
                'group flex items-center gap-3 text-sm font-medium transition-colors',
                'min-h-11 rounded-(--radius-pill) px-4 text-[15px] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-600',
                active
                  ? 'bg-brand-100 font-semibold text-brand-800'
                  : 'text-stone-600 hover:bg-stone-50 hover:text-stone-900',
              )}
            >
              <Icon className={cn('size-5', active ? 'text-brand-700' : 'text-stone-500')} />
              <span className="flex-1">{item.label}</span>
              {!!item.badge && (
                <span
                  className="min-w-6 rounded-(--radius-pill) bg-red-700 px-1.5 py-0.5 text-center text-xs font-bold text-white tabular-nums"
                  aria-label={item.badgeLabel}
                  title={item.badgeLabel}
                >
                  {item.badge}
                </span>
              )}
            </Link>
          </li>
        );
      })}
    </ul>
  );
}

function SidebarContent({ onNavigate }: { onNavigate?: () => void }) {
  const { tenant, session } = usePanel();
  return (
    <div className="flex h-full flex-col gap-5 px-4 py-5">
      <div className="px-2">
        <PsyBrand />
      </div>
      <nav aria-label="Painel" className="flex-1">
        <NavList onNavigate={onNavigate} />
      </nav>
      <div className="flex items-center gap-3 rounded-2xl bg-stone-50 p-3">
        <span
          aria-hidden="true"
          className="flex size-10 shrink-0 items-center justify-center rounded-full bg-brand-100 text-sm font-semibold text-brand-800"
        >
          {initials(session.user.name)}
        </span>
        <span className="min-w-0">
          <span className="block truncate text-sm font-semibold text-stone-900">
            {session.user.name}
          </span>
          <span className="block truncate text-xs text-stone-500">{tenant.tenantName}</span>
        </span>
      </div>
    </div>
  );
}

function TenantSwitcher() {
  const { session, tenant, switchTenant } = usePanel();
  const toast = useToast();
  const [switching, setSwitching] = useState(false);
  const others = session.memberships.length > 1;

  const name = (
    <span className="flex min-w-0 items-center gap-2.5">
      <span className="flex size-9 shrink-0 items-center justify-center rounded-full bg-brand-100 text-xs font-bold text-brand-800">
        {initials(tenant.tenantName)}
      </span>
      <span className="min-w-0 text-left">
        <span className="block text-xs leading-tight font-medium text-stone-500">Consultório</span>
        <span className="block truncate leading-tight font-semibold text-stone-900">
          {tenant.tenantName}
        </span>
      </span>
    </span>
  );

  if (!others) return <div className="min-w-0">{name}</div>;

  return (
    <Menu
      align="start"
      triggerLabel={`Empresa ativa: ${tenant.tenantName}. Trocar de empresa`}
      triggerClassName="flex min-w-0 max-w-full items-center gap-2 px-1.5 py-1 hover:bg-stone-100"
      trigger={
        <>
          {name}
          <IconChevronDown className="size-4 shrink-0 text-stone-500" />
        </>
      }
      header={<p className="text-xs font-medium text-stone-500">Trocar de empresa</p>}
      items={session.memberships.map((m) => ({
        key: m.tenantId,
        label: m.tenantName,
        description:
          m.tenantStatus === 'ACTIVE'
            ? m.role === 'ADMIN'
              ? 'Administrador'
              : 'Atendente'
            : 'Empresa suspensa',
        current: m.tenantId === tenant.tenantId,
        disabled: switching || m.tenantStatus !== 'ACTIVE',
        onSelect: async () => {
          if (m.tenantId === tenant.tenantId) return;
          setSwitching(true);
          try {
            await switchTenant(m.tenantId);
            toast.success(`Agora você está em ${m.tenantName}.`);
          } catch (e) {
            toast.error(errorMessage(e));
          } finally {
            setSwitching(false);
          }
        },
      }))}
    />
  );
}

function UserMenu() {
  const { session, logout } = usePanel();
  const router = useRouter();
  const { user } = session;
  return (
    <Menu
      triggerLabel={`Menu do usuário ${user.name}`}
      triggerClassName="flex items-center gap-2 p-1 hover:bg-stone-100"
      trigger={
        <>
          <span className="flex size-8 items-center justify-center rounded-full bg-stone-800 text-xs font-semibold text-white">
            {initials(user.name)}
          </span>
          <span className="hidden max-w-40 truncate text-sm font-medium text-stone-800 md:block">
            {user.name}
          </span>
          <IconChevronDown className="hidden size-4 text-stone-500 md:block" />
        </>
      }
      header={
        <div className="min-w-0">
          <p className="truncate text-sm font-semibold text-stone-900">{user.name}</p>
          <p className="truncate text-xs text-stone-500">{user.email}</p>
        </div>
      }
      items={[
        ...(user.platformRole === 'ADMIN'
          ? [
              {
                key: 'platform',
                label: 'Console de operação',
                onSelect: () => router.push('/platform'),
              },
            ]
          : []),
        { key: 'logout', label: 'Sair', danger: true, onSelect: () => void logout() },
      ]}
    />
  );
}

/** Gaveta da navegação em telas estreitas (<dialog> nativo: foco preso e Esc). */
function MobileNav() {
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLDialogElement>(null);
  const pathname = usePathname();

  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) d.showModal();
    if (!open && d.open) d.close();
  }, [open]);

  useEffect(() => {
    setOpen(false);
  }, [pathname]);

  return (
    <>
      <button
        type="button"
        onClick={() => setOpen(true)}
        aria-label="Abrir menu"
        className={cn(
          'inline-flex size-9 items-center justify-center rounded-lg text-stone-700 hover:bg-stone-100 lg:hidden',
          focusRing,
        )}
      >
        <IconMenu />
      </button>
      <dialog
        ref={ref}
        aria-label="Menu do painel"
        onClose={() => setOpen(false)}
        onClick={(e) => {
          if (e.target === ref.current) setOpen(false);
        }}
        className="ui-dialog m-0 h-dvh max-h-dvh w-72 max-w-[85vw] bg-white p-0"
      >
        <div className="relative h-full">
          <button
            type="button"
            onClick={() => setOpen(false)}
            aria-label="Fechar menu"
            className="absolute top-5 right-3 z-10 rounded-lg p-1.5 text-stone-600 hover:bg-stone-100 focus-visible:outline-2 focus-visible:outline-brand-600"
          >
            <IconClose />
          </button>
          {open && <SidebarContent onNavigate={() => setOpen(false)} />}
        </div>
      </dialog>
    </>
  );
}

/**
 * Faixa da sessão de suporte (spec 16.4): o operador da Visão Psi está no painel da empresa.
 * Mostra o motivo e o tempo restante; "Sair do suporte" volta ao console.
 */
function SupportBanner() {
  const { session } = usePanel();
  const router = useRouter();
  const toast = useToast();
  const support = session.supportSession;
  const [now, setNow] = useState(() => Date.now());
  const [leaving, setLeaving] = useState(false);

  useEffect(() => {
    if (!support) return;
    const timer = setInterval(() => setNow(Date.now()), 30_000);
    return () => clearInterval(timer);
  }, [support]);

  if (!support) return null;
  const minutes = Math.max(0, Math.ceil((Date.parse(support.expiresAt) - now) / 60_000));

  async function leave() {
    setLeaving(true);
    try {
      await panelApi.auth.endSupport();
      router.replace('/platform');
    } catch (e) {
      toast.error(errorMessage(e));
      setLeaving(false);
    }
  }

  return (
    <div
      role="status"
      className="flex flex-wrap items-center gap-x-3 gap-y-1 border-b border-amber-300 bg-amber-50 px-3 py-2 text-sm text-amber-900 sm:px-5"
    >
      <strong className="font-semibold">Modo suporte Visão Psi</strong>
      <span className="min-w-0 flex-1 truncate">
        Motivo: {support.reason || 'não informado'} · {minutes} min restantes · ações registradas na
        auditoria
      </span>
      <button
        type="button"
        onClick={() => void leave()}
        disabled={leaving}
        className={cn(
          'rounded-md border border-amber-400 bg-white px-3 py-1 font-medium hover:bg-amber-100 disabled:opacity-60',
          focusRing,
        )}
      >
        {leaving ? 'Saindo…' : 'Sair do suporte'}
      </button>
    </div>
  );
}

/** Layout do painel da empresa (spec 8.1): barra lateral, topo e conteúdo. */
export function PanelShell({ children }: { children: ReactNode }) {
  return (
    <div data-theme="psy" className="flex h-dvh overflow-hidden bg-stone-50 lg:gap-0">
      <a
        href="#conteudo"
        className="sr-only z-50 rounded-lg bg-white px-3 py-2 font-medium text-brand-800 focus:not-sr-only focus:fixed focus:top-2 focus:left-2"
      >
        Pular para o conteúdo
      </a>
      <aside className="hidden w-72 shrink-0 p-4 pr-0 lg:block">
        <div className="h-full overflow-y-auto rounded-xl bg-white shadow-[0_1px_3px_rgb(31_45_40/0.06)]">
          <SidebarContent />
        </div>
      </aside>
      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex h-16 shrink-0 items-center gap-2 bg-transparent px-3 sm:px-5">
          <MobileNav />
          <div className="flex min-w-0 flex-1 items-center gap-2">
            <TenantSwitcher />
          </div>
          <UserMenu />
        </header>
        <SupportBanner />
        <SubscriptionBanner />
        <main id="conteudo" tabIndex={-1} className="min-h-0 flex-1 overflow-y-auto outline-none">
          {children}
        </main>
      </div>
    </div>
  );
}

/** Título e ações no topo de cada tela. */
export function PageHeader({
  title,
  description,
  actions,
}: {
  title: string;
  description?: ReactNode;
  actions?: ReactNode;
}) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-3">
      <div className="min-w-0">
        <h1 className="text-2xl font-semibold tracking-tight text-stone-900">{title}</h1>
        {description && <p className="mt-1 text-sm text-stone-600">{description}</p>}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  );
}

/** Área padrão de uma tela com rolagem. */
export function PageContainer({
  children,
  className,
}: {
  children: ReactNode;
  className?: string;
}) {
  return (
    <div
      className={cn(
        'mx-auto flex max-w-(--page-max) flex-col gap-6 px-4 py-6 sm:px-6 lg:py-8',
        className,
      )}
    >
      {children}
    </div>
  );
}
