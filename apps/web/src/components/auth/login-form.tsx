'use client';

import { loginRequestSchema } from '@rhrosa/contracts';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/button';
import { PasswordInput, WithLeadingIcon } from '@/components/auth/auth-fields';
import { Field } from '@/components/ui/field';
import { IconMail } from '@/components/ui/icons';
import { EmailInput } from '@/components/ui/inputs';
import { Alert } from '@/components/ui/states';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';
import { homeFor, safeNext } from '@/lib/session-routing';

const NO_ACCESS = 'Sua conta não tem acesso a nenhuma empresa. Fale com a equipe da Visão Psi.';

export function LoginForm() {
  const router = useRouter();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [fieldErrors, setFieldErrors] = useState<{ email?: string; password?: string }>({});
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  // Fechado até a API dizer o contrário: não mostra "Criar conta" onde o cadastro não existe.
  const [signupOpen, setSignupOpen] = useState(false);

  useEffect(() => {
    panelApi.auth
      .signupStatus()
      .then((s) => setSignupOpen(s.enabled))
      .catch(() => setSignupOpen(false));
  }, []);
  const errorRef = useRef<HTMLDivElement>(null);

  // Quem já tem sessão vai direto para o painel.
  useEffect(() => {
    let cancelled = false;
    panelApi.auth
      .me()
      .then((session) => {
        const home = homeFor(session);
        if (!cancelled && home) router.replace(home);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [router]);

  useEffect(() => {
    if (error) errorRef.current?.focus();
  }, [error]);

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
      const session = await panelApi.auth.login(parsed.data);
      const next = safeNext(new URLSearchParams(window.location.search).get('next'));
      const home = homeFor(session);
      if (!home) {
        setError(NO_ACCESS);
        setSubmitting(false);
        return;
      }
      router.replace(home === '/painel' && next ? next : home);
    } catch (err) {
      setSubmitting(false);
      if (err instanceof ApiRequestError && err.status === 401) {
        setError('E-mail ou senha incorretos. Confira e tente de novo.');
      } else if (err instanceof ApiRequestError && err.code === 'TENANT_SUSPENDED') {
        setError(`${err.message}. Fale com a equipe da Visão Psi.`);
      } else if (err instanceof ApiRequestError && err.code === 'RATE_LIMITED') {
        setError(
          'Muitas tentativas seguidas. Aguarde alguns minutos e tente de novo, ou use "Esqueci minha senha".',
        );
      } else {
        setError(errorMessage(err));
      }
    }
  }

  return (
    <div>
      <h1 className="text-center text-2xl font-bold tracking-tight text-brand-900">
        Acesse sua conta
      </h1>
      <p className="mt-1 text-center text-sm text-stone-600">
        Entre no VisaOpsi para gerenciar seu consultório.
      </p>
      <form onSubmit={onSubmit} noValidate className="mt-6 flex flex-col gap-4">
        {error && (
          <div ref={errorRef} tabIndex={-1} className="outline-none">
            <Alert tone="danger">{error}</Alert>
          </div>
        )}
        <Field label="E-mail" error={fieldErrors.email}>
          {(p) => (
            <WithLeadingIcon icon={<IconMail className="size-5" />}>
              <EmailInput
                {...p}
                className="pl-10"
                placeholder="seu@email.com"
                value={email}
                onValueChange={setEmail}
              />
            </WithLeadingIcon>
          )}
        </Field>
        <Field
          label="Senha"
          error={fieldErrors.password}
          labelAction={
            <Link
              href="/esqueci-senha"
              className="text-sm font-semibold text-brand-700 underline-offset-2 hover:underline"
            >
              Esqueceu sua senha?
            </Link>
          }
        >
          {(p) => (
            <PasswordInput
              {...p}
              autoComplete="current-password"
              placeholder="Sua senha"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
          )}
        </Field>
        <Button type="submit" loading={submitting} className="mt-2 h-11 w-full">
          {submitting ? 'Entrando…' : 'Entrar'}
        </Button>
      </form>
      {signupOpen ? (
        <p className="mt-6 text-center text-sm text-stone-600">
          Psicólogo(a) e ainda não tem conta?{' '}
          <Link
            href="/cadastro"
            className="font-semibold text-brand-700 underline-offset-2 hover:underline"
          >
            Criar conta
          </Link>
        </p>
      ) : (
        <p className="mt-6 text-center text-sm text-stone-600">
          O acesso é por convite. Se você recebeu um e-mail de convite, use o link dele.
        </p>
      )}
    </div>
  );
}
