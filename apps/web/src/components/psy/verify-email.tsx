'use client';

import Link from 'next/link';
import { useEffect, useState } from 'react';
import { LoadingState, Alert } from '@/components/ui/states';
import { Button } from '@/components/ui/button';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';

type State = { kind: 'loading' } | { kind: 'done' } | { kind: 'error'; message: string };

/** Confirma o e-mail com o token do link recebido. */
export function VerifyEmail({ token }: { token: string | null }) {
  const [state, setState] = useState<State>(
    token
      ? { kind: 'loading' }
      : { kind: 'error', message: 'Link incompleto. Abra o link do e-mail de novo.' },
  );

  useEffect(() => {
    if (!token) return;
    let cancelled = false;
    panelApi.auth
      .verifyEmail(token)
      .then(() => !cancelled && setState({ kind: 'done' }))
      .catch((e) => {
        if (cancelled) return;
        const message =
          e instanceof ApiRequestError && e.code === 'INVITE_USED'
            ? 'Este link já foi usado. Se você já confirmou, é só entrar.'
            : e instanceof ApiRequestError && e.code === 'INVITE_EXPIRED'
              ? 'Este link venceu. Entre no painel para pedir outro.'
              : errorMessage(e);
        setState({ kind: 'error', message });
      });
    return () => {
      cancelled = true;
    };
  }, [token]);

  return (
    <div>
      <h1 className="text-center text-2xl font-semibold tracking-tight text-stone-900">
        Confirmar e-mail
      </h1>
      <div className="mt-6 flex flex-col gap-4">
        {state.kind === 'loading' && <LoadingState label="Confirmando…" />}
        {state.kind === 'done' && <Alert tone="success">E-mail confirmado. Obrigado!</Alert>}
        {state.kind === 'error' && <Alert tone="danger">{state.message}</Alert>}
        {state.kind !== 'loading' && (
          <Link href="/painel">
            <Button className="w-full">Ir para o painel</Button>
          </Link>
        )}
      </div>
    </div>
  );
}
