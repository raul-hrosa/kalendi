'use client';

import type { Session } from '@rhrosa/contracts';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useEffect, useState } from 'react';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { cn, focusRing } from '@/components/ui/cn';
import { IconChevronRight } from '@/components/ui/icons';
import { Spinner } from '@/components/ui/spinner';
import { Alert, ErrorState, LoadingState } from '@/components/ui/states';
import { initials } from '@/lib/format';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';

const BUSINESS_LABEL = {
  CLINIC: 'Clínica',
  SALON: 'Salão',
  PSYCHOLOGIST: 'Psicólogo',
  OTHER: 'Negócio',
} as const;

/** Escolha da empresa quando o usuário tem vários vínculos (spec 7.1). */
export function TenantChooser() {
  const router = useRouter();
  const [session, setSession] = useState<Session | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [pending, setPending] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    panelApi.auth
      .me()
      .then((s) => {
        if (cancelled) return;
        if (s.memberships.length === 0) {
          router.replace(s.user.platformRole === 'ADMIN' ? '/platform' : '/login');
          return;
        }
        setSession(s);
      })
      .catch((e: unknown) => {
        if (cancelled) return;
        if (e instanceof ApiRequestError && e.status === 401) router.replace('/login');
        else setLoadError(errorMessage(e));
      });
    return () => {
      cancelled = true;
    };
  }, [router, attempt]);

  async function choose(tenantId: string) {
    setPending(tenantId);
    setError(null);
    try {
      await panelApi.auth.switchTenant(tenantId);
      router.replace('/painel');
    } catch (e) {
      setError(errorMessage(e));
      setPending(null);
    }
  }

  async function logout() {
    await panelApi.auth.logout().catch(() => {});
    router.replace('/login');
  }

  if (loadError)
    return (
      <ErrorState
        message={loadError}
        onRetry={() => {
          setLoadError(null);
          setAttempt((n) => n + 1);
        }}
      />
    );
  if (!session) return <LoadingState />;

  return (
    <div>
      <h1 className="text-center text-2xl font-semibold tracking-tight text-stone-900">
        Escolha a empresa
      </h1>
      <p className="mt-1 text-center text-sm text-stone-600">
        Olá, {session.user.name.split(' ')[0]}. Você tem acesso a mais de uma empresa. Dá para
        trocar depois pelo topo do painel.
      </p>
      {error && (
        <Alert tone="danger" className="mt-4">
          {error}
        </Alert>
      )}
      <ul className="mt-6 flex flex-col gap-2">
        {session.memberships.map((m) => {
          const active = m.tenantStatus === 'ACTIVE';
          return (
            <li key={m.tenantId}>
              <button
                type="button"
                disabled={!active || pending !== null}
                onClick={() => choose(m.tenantId)}
                className={cn(
                  'flex w-full items-center gap-3 rounded-xl border border-stone-200 bg-white p-3 text-left shadow-xs transition-colors hover:border-brand-300 hover:bg-brand-50/40 disabled:cursor-not-allowed disabled:opacity-60',
                  focusRing,
                )}
              >
                <span className="flex size-10 shrink-0 items-center justify-center rounded-lg bg-brand-50 text-sm font-bold text-brand-800 ring-1 ring-brand-200 ring-inset">
                  {initials(m.tenantName)}
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate font-semibold text-stone-900">
                    {m.tenantName}
                  </span>
                  <span className="block text-xs text-stone-500">
                    {BUSINESS_LABEL[m.businessType]} ·{' '}
                    {m.role === 'ADMIN' ? 'Administrador' : 'Atendente'}
                  </span>
                </span>
                {!active && <Badge tone="danger">Suspensa</Badge>}
                {pending === m.tenantId ? (
                  <Spinner className="size-5 text-brand-700" />
                ) : (
                  <IconChevronRight className="size-5 text-stone-400" />
                )}
              </button>
            </li>
          );
        })}
      </ul>
      <div className="mt-6 flex flex-wrap items-center justify-between gap-2 text-sm">
        {session.user.platformRole === 'ADMIN' ? (
          <Link
            href="/platform"
            className="font-medium text-brand-700 underline-offset-2 hover:underline"
          >
            Ir para o console de operação
          </Link>
        ) : (
          <span />
        )}
        <Button variant="ghost" size="sm" onClick={logout}>
          Sair
        </Button>
      </div>
    </div>
  );
}
