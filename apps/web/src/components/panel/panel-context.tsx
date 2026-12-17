'use client';

import type { Session } from '@rhrosa/contracts';
import { usePathname, useRouter } from 'next/navigation';
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react';
import { LoadingState, ErrorState } from '@/components/ui/states';
import { DEFAULT_TIMEZONE } from '@/lib/format';
import { ApiRequestError, errorMessage, setUnauthorizedListener } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';
import { homeFor } from '@/lib/session-routing';

type ActiveSession = Session & { activeTenant: NonNullable<Session['activeTenant']> };

interface PanelContextValue {
  session: ActiveSession;
  tenant: ActiveSession['activeTenant'];
  /** Fuso da empresa ativa (datas e horários do painel). */
  timezone: string;
  switchTenant: (tenantId: string, options?: { stay?: boolean }) => Promise<void>;
  /** Relê /auth/me (ex.: depois de renomear a empresa). */
  refreshSession: () => void;
  logout: () => Promise<void>;
}

const PanelContext = createContext<PanelContextValue | null>(null);

export function usePanel(): PanelContextValue {
  const ctx = useContext(PanelContext);
  if (!ctx) throw new Error('usePanel fora do PanelProvider');
  return ctx;
}

type LoadState =
  | { kind: 'loading' }
  | { kind: 'error'; message: string }
  | { kind: 'ready'; session: ActiveSession };

/**
 * Sessão do painel da empresa: confere /auth/me, redireciona quem não tem empresa
 * ativa e carrega o que todas as telas usam (fuso).
 */
export function PanelProvider({ children }: { children: ReactNode }) {
  const router = useRouter();
  const pathname = usePathname();
  const [state, setState] = useState<LoadState>({ kind: 'loading' });
  const [attempt, setAttempt] = useState(0);
  const [timezone, setTimezone] = useState(DEFAULT_TIMEZONE);

  const toLogin = useCallback(() => {
    const next = typeof window !== 'undefined' ? window.location.pathname : pathname;
    router.replace(`/login?next=${encodeURIComponent(next)}`);
  }, [router, pathname]);

  useEffect(() => {
    setUnauthorizedListener(() => toLogin());
    return () => setUnauthorizedListener(null);
  }, [toLogin]);

  useEffect(() => {
    let cancelled = false;
    panelApi.auth
      .me()
      .then((session) => {
        if (cancelled) return;
        if (!session.activeTenant) {
          router.replace(homeFor(session) ?? '/login');
          return;
        }
        setState({ kind: 'ready', session: session as ActiveSession });
      })
      .catch((e: unknown) => {
        if (cancelled) return;
        if (e instanceof ApiRequestError && e.status === 401) return; // listener → /login
        setState({ kind: 'error', message: errorMessage(e) });
      });
    return () => {
      cancelled = true;
    };
  }, [attempt, router]);

  const tenantId = state.kind === 'ready' ? state.session.activeTenant.tenantId : null;

  // Fuso da empresa ativa.
  useEffect(() => {
    if (!tenantId) return;
    let cancelled = false;
    panelApi.settings
      .get()
      .then((s) => {
        if (!cancelled) setTimezone(s.tenant.timezone);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [tenantId]);

  const switchTenant = useCallback(
    async (id: string, options?: { stay?: boolean }) => {
      const session = await panelApi.auth.switchTenant(id);
      if (!session.activeTenant) throw new Error('Empresa não ativada');
      setState({ kind: 'ready', session: session as ActiveSession });
      if (!options?.stay) router.push('/painel');
    },
    [router],
  );

  const refreshSession = useCallback(() => {
    panelApi.auth
      .me()
      .then((session) => {
        if (session.activeTenant) setState({ kind: 'ready', session: session as ActiveSession });
      })
      .catch(() => {});
  }, []);

  const logout = useCallback(async () => {
    await panelApi.auth.logout().catch(() => {});
    router.replace('/login');
  }, [router]);

  const value = useMemo<PanelContextValue | null>(() => {
    if (state.kind !== 'ready') return null;
    return {
      session: state.session,
      tenant: state.session.activeTenant,
      timezone,
      switchTenant,
      refreshSession,
      logout,
    };
  }, [state, timezone, switchTenant, refreshSession, logout]);

  if (state.kind === 'error') {
    return (
      <div className="flex min-h-dvh items-center justify-center">
        <ErrorState
          message={state.message}
          onRetry={() => {
            setState({ kind: 'loading' });
            setAttempt((n) => n + 1);
          }}
        />
      </div>
    );
  }
  if (!value) {
    return <LoadingState className="min-h-dvh" label="Abrindo o painel…" />;
  }
  return (
    <PanelContext.Provider value={value}>
      {/* Trocar de empresa remonta as telas: nada da empresa anterior fica na memória. */}
      <div key={value.tenant.tenantId} className="contents">
        {children}
      </div>
    </PanelContext.Provider>
  );
}
