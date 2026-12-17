'use client';

import { loginRequestSchema } from '@rhrosa/contracts';
import { useRouter } from 'next/navigation';
import { useEffect, useState, type FormEvent } from 'react';
import { platformApi, PlatformApiError } from './api';
import { errorMessage } from './labels';
import { Button, Field, Input, Notice } from './ui';

/** Só aceita caminhos internos do console como destino depois do login. */
function safeConsoleNext(next: string | null): string {
  if (!next || !next.startsWith('/platform') || next.startsWith('//')) return '/platform';
  if (next.startsWith('/platform/entrar')) return '/platform';
  return next;
}

/**
 * Entrada própria do console de operação: não leva ao painel das psicólogas, não tem
 * cadastro e só deixa passar quem tem papel de operador da plataforma.
 */
export function PlatformLogin() {
  const router = useRouter();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [fieldErrors, setFieldErrors] = useState<{ email?: string; password?: string }>({});
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const next = () => safeConsoleNext(new URLSearchParams(window.location.search).get('next'));

  // Operador que já tem sessão vai direto ao console.
  useEffect(() => {
    let cancelled = false;
    platformApi
      .me()
      .then((s) => {
        if (!cancelled && s.user.platformRole === 'ADMIN') router.replace(next());
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [router]);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    const parsed = loginRequestSchema.safeParse({ email, password });
    if (!parsed.success) {
      const errs: { email?: string; password?: string } = {};
      for (const issue of parsed.error.issues) {
        const key = issue.path[0] as 'email' | 'password';
        errs[key] ??= key === 'email' && !email.trim() ? 'Informe o e-mail' : issue.message;
      }
      setFieldErrors(errs);
      return;
    }
    setFieldErrors({});
    setSubmitting(true);
    try {
      const session = await platformApi.login(parsed.data);
      if (session.user.platformRole !== 'ADMIN') {
        // Conta comum não entra por aqui: encerra a sessão que acabou de abrir.
        await platformApi.logout().catch(() => undefined);
        setError('Esta conta não tem acesso ao console de operação.');
        setSubmitting(false);
        return;
      }
      router.replace(next());
    } catch (err) {
      setSubmitting(false);
      if (err instanceof PlatformApiError && err.status === 401) {
        setError('E-mail ou senha incorretos.');
      } else if (err instanceof PlatformApiError && err.code === 'RATE_LIMITED') {
        setError('Muitas tentativas seguidas. Aguarde alguns minutos e tente de novo.');
      } else {
        setError(errorMessage(err));
      }
    }
  }

  return (
    <div className="grid min-h-dvh place-items-center bg-slate-100 px-4 text-slate-900">
      <div className="w-full max-w-sm">
        <div className="mb-6 flex items-center justify-center gap-2 font-semibold tracking-tight">
          <span
            aria-hidden
            className="grid size-8 place-items-center rounded bg-indigo-500 text-sm font-bold text-white"
          >
            R
          </span>
          <span>
            RHROSA <span className="font-normal text-slate-500">Operação</span>
          </span>
        </div>
        <div className="rounded-lg border border-slate-200 bg-white p-6 shadow-sm">
          <h1 className="text-lg font-semibold">Entrar no console</h1>
          <p className="mt-1 text-sm text-slate-600">Acesso restrito à equipe RHROSA.</p>
          <form onSubmit={onSubmit} noValidate className="mt-5 flex flex-col gap-4">
            {error && <Notice tone="error">{error}</Notice>}
            <Field label="E-mail" error={fieldErrors.email}>
              {(p) => (
                <Input
                  {...p}
                  type="email"
                  autoComplete="username"
                  autoFocus
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                />
              )}
            </Field>
            <Field label="Senha" error={fieldErrors.password}>
              {(p) => (
                <Input
                  {...p}
                  type="password"
                  autoComplete="current-password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                />
              )}
            </Field>
            <Button type="submit" loading={submitting} className="mt-1 w-full">
              {submitting ? 'Entrando…' : 'Entrar'}
            </Button>
          </form>
        </div>
      </div>
    </div>
  );
}
