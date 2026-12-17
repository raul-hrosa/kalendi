'use client';

import { VisaOpsiLogo } from '@/components/brand/visaopsi-logo';
import type { Session } from '@rhrosa/contracts';
import Link from 'next/link';
import { usePathname, useRouter } from 'next/navigation';
import { createContext, useContext, useEffect, useState, type ReactNode } from 'react';
import { platformApi, PlatformApiError } from './api';
import { errorMessage } from './labels';
import { Button, cx, ErrorState, Loading } from './ui';

const SessionContext = createContext<Session | null>(null);
export const usePlatformSession = () => useContext(SessionContext);

const NAV = [
  { href: '/platform', label: 'Visão geral', exact: true },
  { href: '/platform/empresas', label: 'Empresas' },
  { href: '/platform/planos', label: 'Planos' },
  { href: '/platform/parceiros', label: 'Parceiros' },
  { href: '/platform/auditoria', label: 'Auditoria' },
];

/**
 * Moldura do console (spec 8.3 e 16): cabeçalho verde-escuro com a marca Visão Psi, para não ser
 * confundido com o painel de uma empresa. Sem sessão, vai para /platform/entrar; sem
 * platform_role ADMIN, mostra acesso negado.
 */
export function PlatformShell({ children }: { children: ReactNode }) {
  const router = useRouter();
  const pathname = usePathname();
  const [session, setSession] = useState<Session | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [menuOpen, setMenuOpen] = useState(false);
  const [attempt, setAttempt] = useState(0);

  // A sessão é carregada uma vez (e de novo em "Tentar de novo"), não a cada navegação.
  useEffect(() => {
    let alive = true;
    platformApi
      .me()
      .then((s) => alive && setSession(s))
      .catch((e: unknown) => {
        if (!alive) return;
        if (e instanceof PlatformApiError && e.status === 401) {
          router.replace(`/platform/entrar?next=${encodeURIComponent(window.location.pathname)}`);
        } else setError(e);
      });
    return () => {
      alive = false;
    };
  }, [attempt, router]);

  useEffect(() => setMenuOpen(false), [pathname]);

  async function logout() {
    await platformApi.logout().catch(() => undefined);
    router.replace('/platform/entrar');
  }

  const isActive = (item: (typeof NAV)[number]) =>
    item.exact ? pathname === item.href : pathname.startsWith(item.href);

  return (
    <div className="min-h-dvh bg-slate-100 text-slate-900">
      <a
        href="#conteudo"
        className="sr-only focus:not-sr-only focus:absolute focus:left-2 focus:top-2 focus:z-50 focus:rounded focus:bg-white focus:px-3 focus:py-2"
      >
        Pular para o conteúdo
      </a>
      <header className="bg-brand-950 text-white">
        <div className="mx-auto flex h-14 max-w-7xl items-center gap-4 px-4">
          <Link href="/platform" className="flex items-center gap-2 font-semibold tracking-tight">
            <VisaOpsiLogo onDark variant="symbol" className="h-7" />
            <span>
              Visão Psi <span className="font-normal text-slate-400">Operação</span>
            </span>
          </Link>
          <nav aria-label="Console" className="ml-4 hidden gap-1 md:flex">
            {NAV.map((item) => (
              <Link
                key={item.href}
                href={item.href}
                aria-current={isActive(item) ? 'page' : undefined}
                className={cx(
                  'rounded-md px-3 py-1.5 text-sm',
                  isActive(item)
                    ? 'bg-brand-800 text-white'
                    : 'text-slate-300 hover:bg-brand-900 hover:text-white',
                )}
              >
                {item.label}
              </Link>
            ))}
          </nav>
          <div className="ml-auto hidden items-center gap-3 md:flex">
            {session && (
              <span className="text-sm text-slate-300" title={session.user.email}>
                {session.user.name}
              </span>
            )}
            <button
              type="button"
              onClick={logout}
              className="rounded-md px-3 py-1.5 text-sm text-slate-300 hover:bg-brand-900 hover:text-white"
            >
              Sair
            </button>
          </div>
          <button
            type="button"
            className="ml-auto rounded-md p-2 text-slate-200 hover:bg-brand-900 md:hidden"
            aria-expanded={menuOpen}
            aria-controls="menu-console"
            onClick={() => setMenuOpen((v) => !v)}
          >
            <span className="sr-only">Menu</span>
            <svg aria-hidden viewBox="0 0 20 20" className="size-5" fill="currentColor">
              <path d="M3 5h14v2H3zm0 4h14v2H3zm0 4h14v2H3z" />
            </svg>
          </button>
        </div>
        {menuOpen && (
          <nav
            id="menu-console"
            aria-label="Console"
            className="flex flex-col gap-1 border-t border-brand-900 px-4 py-3 md:hidden"
          >
            {NAV.map((item) => (
              <Link
                key={item.href}
                href={item.href}
                aria-current={isActive(item) ? 'page' : undefined}
                className={cx(
                  'rounded-md px-3 py-2 text-sm',
                  isActive(item) ? 'bg-brand-800 text-white' : 'text-slate-300',
                )}
              >
                {item.label}
              </Link>
            ))}
            <button
              type="button"
              onClick={logout}
              className="rounded-md px-3 py-2 text-left text-sm text-slate-300"
            >
              Sair{session ? ` (${session.user.name})` : ''}
            </button>
          </nav>
        )}
      </header>
      <main id="conteudo" className="mx-auto max-w-7xl px-4 py-6">
        {error ? (
          <ErrorState
            message={errorMessage(error)}
            onRetry={() => {
              setError(null);
              setAttempt((n) => n + 1);
            }}
          />
        ) : !session ? (
          <Loading label="Verificando acesso…" />
        ) : session.user.platformRole !== 'ADMIN' ? (
          <div className="mx-auto max-w-md rounded-lg border border-slate-200 bg-white p-6 text-center">
            <h1 className="text-lg font-semibold">Acesso restrito</h1>
            <p className="mt-2 text-sm text-slate-600">
              O console de operação é só para a equipe da Visão Psi.
            </p>
            <Button className="mt-4" onClick={() => router.replace('/painel')}>
              Ir para o painel
            </Button>
          </div>
        ) : (
          <SessionContext.Provider value={session}>{children}</SessionContext.Provider>
        )}
      </main>
    </div>
  );
}

export function PageHeader({
  title,
  description,
  actions,
  back,
}: {
  title: ReactNode;
  description?: ReactNode;
  actions?: ReactNode;
  back?: { href: string; label: string };
}) {
  return (
    <div className="mb-6 flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
      <div className="min-w-0">
        {back && (
          <Link href={back.href} className="text-sm text-brand-700 hover:underline">
            ← {back.label}
          </Link>
        )}
        <h1 className="mt-1 text-2xl font-semibold tracking-tight text-slate-900">{title}</h1>
        {description && <div className="mt-1 text-sm text-slate-600">{description}</div>}
      </div>
      {actions && <div className="flex flex-wrap gap-2">{actions}</div>}
    </div>
  );
}
