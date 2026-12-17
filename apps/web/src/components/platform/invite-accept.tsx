'use client';

import Link from 'next/link';
import { useState, type FormEvent } from 'react';
import { invitesApi, PlatformApiError } from './api';
import { BUSINESS_LABEL, errorMessage, useLoader } from './labels';
import { Button, Field, Input, Loading, Notice } from './ui';

const MIN_PASSWORD = 8;

/** Aceite público do convite ou da redefinição de senha (spec 7.1). */
export function InviteAccept({ token }: { token: string }) {
  const { data, error } = useLoader(() => invitesApi.get(token), [token]);
  const [name, setName] = useState('');
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [done, setDone] = useState<string | null>(null);

  const reset = data?.purpose === 'PASSWORD_RESET';
  const confirmExisting = data && !reset && data.accountExists;
  const askName = data && !reset && !data.accountExists && !data.name;

  async function submit(e: FormEvent) {
    e.preventDefault();
    const next: Record<string, string> = {};
    if (askName && name.trim().length < 2) next['name'] = 'Informe seu nome';
    if (password.length < MIN_PASSWORD)
      next['password'] = `Use pelo menos ${MIN_PASSWORD} caracteres`;
    if (!confirmExisting && password !== confirm) next['confirm'] = 'As senhas não conferem';
    setErrors(next);
    if (Object.keys(next).length > 0) return;
    setSubmitting(true);
    setSubmitError(null);
    try {
      const res = await invitesApi.accept(token, {
        password,
        ...(askName ? { name: name.trim() } : {}),
      });
      setDone(res.email);
    } catch (err) {
      if (err instanceof PlatformApiError && err.fieldError('name')) {
        setErrors({ name: err.fieldError('name')! });
      } else setSubmitError(errorMessage(err));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="flex min-h-dvh flex-col bg-slate-100">
      <header className="bg-slate-900 px-4 py-3 text-white">
        <div className="mx-auto flex max-w-md items-center gap-2 font-semibold">
          <span
            aria-hidden
            className="grid size-7 place-items-center rounded bg-indigo-500 text-sm"
          >
            R
          </span>
          RHROSA Automation
        </div>
      </header>
      <main className="mx-auto w-full max-w-md flex-1 px-4 py-10">
        <div className="rounded-lg border border-slate-200 bg-white p-6 shadow-sm">
          {error && !data ? (
            <div className="flex flex-col gap-4">
              <h1 className="text-xl font-semibold text-slate-900">Link indisponível</h1>
              <Notice tone="error">{errorMessage(error)}</Notice>
              <Link href="/login" className="text-sm font-medium text-indigo-700 hover:underline">
                Ir para o login
              </Link>
            </div>
          ) : !data ? (
            <Loading label="Conferindo o link…" />
          ) : done ? (
            <div className="flex flex-col gap-4">
              <h1 className="text-xl font-semibold text-slate-900">
                {reset ? 'Senha redefinida' : 'Convite aceito'}
              </h1>
              <Notice tone="success">
                Tudo certo. Entre com <strong>{done}</strong> e a sua senha.
              </Notice>
              <Link
                href={`/login?email=${encodeURIComponent(done)}`}
                className="inline-flex justify-center rounded-md bg-indigo-600 px-4 py-2 text-sm font-medium text-white hover:bg-indigo-700"
              >
                Ir para o login
              </Link>
            </div>
          ) : (
            <form onSubmit={submit} noValidate className="flex flex-col gap-4">
              <div>
                <h1 className="text-xl font-semibold text-slate-900">
                  {reset ? 'Defina uma nova senha' : `Convite para ${data.tenant.name}`}
                </h1>
                <p className="mt-1 text-sm text-slate-600">
                  {reset
                    ? `Conta ${data.email}.`
                    : `Você foi convidado como administrador do painel de ${data.tenant.name} (${BUSINESS_LABEL[data.tenant.businessType].toLowerCase()}).`}
                </p>
              </div>
              <Field label="E-mail">
                {(p) => <Input {...p} value={data.email} readOnly disabled />}
              </Field>
              {askName && (
                <Field label="Seu nome" error={errors['name']}>
                  {(p) => (
                    <Input
                      {...p}
                      autoComplete="name"
                      value={name}
                      maxLength={80}
                      onChange={(e) => setName(e.target.value)}
                    />
                  )}
                </Field>
              )}
              {confirmExisting && (
                <Notice tone="info">
                  Você já tem conta na RHROSA. Informe a sua senha atual para aceitar o convite.
                </Notice>
              )}
              <Field
                label={confirmExisting ? 'Senha atual' : reset ? 'Nova senha' : 'Crie uma senha'}
                hint={confirmExisting ? undefined : `Mínimo de ${MIN_PASSWORD} caracteres.`}
                error={errors['password']}
              >
                {(p) => (
                  <Input
                    {...p}
                    type="password"
                    autoComplete={confirmExisting ? 'current-password' : 'new-password'}
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                  />
                )}
              </Field>
              {!confirmExisting && (
                <Field label="Repita a senha" error={errors['confirm']}>
                  {(p) => (
                    <Input
                      {...p}
                      type="password"
                      autoComplete="new-password"
                      value={confirm}
                      onChange={(e) => setConfirm(e.target.value)}
                    />
                  )}
                </Field>
              )}
              {submitError && <Notice tone="error">{submitError}</Notice>}
              <Button type="submit" loading={submitting}>
                {reset ? 'Salvar senha' : 'Aceitar convite'}
              </Button>
              <p className="text-xs text-slate-500">
                Link válido até {new Date(data.expiresAt).toLocaleString('pt-BR')}.
              </p>
              <p className="text-xs text-slate-500">
                Ao continuar, você concorda com os{' '}
                <Link href="/termos" className="underline">
                  Termos de Uso
                </Link>{' '}
                e a{' '}
                <Link href="/privacidade" className="underline">
                  Política de Privacidade
                </Link>
                .
              </p>
            </form>
          )}
        </div>
      </main>
    </div>
  );
}
