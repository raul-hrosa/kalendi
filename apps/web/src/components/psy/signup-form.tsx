'use client';

import { signupRequestSchema, TRIAL_DAYS } from '@rhrosa/contracts';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/button';
import { Field, Input } from '@/components/ui/field';
import { EmailInput, NameInput, SlugInput } from '@/components/ui/inputs';
import { Alert } from '@/components/ui/states';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';
import { check, useTouched } from '@/lib/validate';

/** Endereço sugerido a partir do nome: minúsculas, sem acento, hifens. */
export function slugFromName(name: string): string {
  return name
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 40)
    .replace(/-+$/g, '');
}

/** Cadastro do psicólogo: cria a conta, abre a sessão e leva ao painel com o teste grátis. */
export function SignupForm() {
  const router = useRouter();
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [slug, setSlug] = useState('');
  const [slugTouched, setSlugTouched] = useState(false);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const { touched, touch, touchAll } = useTouched();

  const effectiveSlug = slugTouched ? slug : slugFromName(name);
  const live: Record<string, string | undefined> = {
    name: check.name(name, 'Informe seu nome'),
    email: check.email(email),
    password:
      password.length === 0
        ? 'Informe a senha'
        : password.length < 8
          ? 'Use pelo menos 8 caracteres'
          : undefined,
  };
  const shown = (k: string) => (touched[k] ? live[k] : undefined) ?? errors[k];

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setFormError(null);
    touchAll(['name', 'email', 'password']);
    const parsed = signupRequestSchema.safeParse({
      name,
      email,
      password,
      ...(effectiveSlug ? { slug: effectiveSlug } : {}),
    });
    if (!parsed.success) {
      const next: Record<string, string> = {};
      for (const issue of parsed.error.issues) next[String(issue.path[0])] ??= issue.message;
      setErrors(next);
      return;
    }
    setErrors({});
    setSubmitting(true);
    try {
      await panelApi.auth.signup(parsed.data);
      router.replace('/painel');
    } catch (err) {
      setSubmitting(false);
      if (err instanceof ApiRequestError && err.code === 'RATE_LIMITED') {
        setFormError('Muitos cadastros deste endereço de rede. Tente novamente mais tarde.');
      } else if (err instanceof ApiRequestError && err.status === 409) {
        setFormError(err.message);
      } else if (err instanceof ApiRequestError && Object.keys(err.fieldErrors()).length > 0) {
        setErrors(err.fieldErrors());
      } else {
        setFormError(errorMessage(err));
      }
    }
  }

  return (
    <div>
      <h1 className="text-center text-2xl font-semibold tracking-tight text-stone-900">
        Criar conta
      </h1>
      <p className="mt-1 text-center text-sm text-stone-600">
        {TRIAL_DAYS} dias grátis, sem cartão. Cancele quando quiser.
      </p>
      <form onSubmit={(e) => void onSubmit(e)} noValidate className="mt-6 flex flex-col gap-4">
        {formError && <Alert tone="danger">{formError}</Alert>}
        <Field label="Seu nome" error={shown('name')}>
          {(p) => (
            <NameInput
              {...p}
              autoFocus
              value={name}
              onValueChange={setName}
              onBlur={() => touch('name')}
            />
          )}
        </Field>
        <Field label="E-mail" error={shown('email')}>
          {(p) => (
            <EmailInput
              {...p}
              value={email}
              onValueChange={setEmail}
              onBlur={() => touch('email')}
            />
          )}
        </Field>
        <Field label="Senha" hint="Pelo menos 8 caracteres." error={shown('password')}>
          {(p) => (
            <Input
              {...p}
              type="password"
              autoComplete="new-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
          )}
        </Field>
        <Field
          label="Endereço da sua agenda"
          hint={`agendapsi.app/agenda/${effectiveSlug || 'seu-nome'}`}
          error={errors['slug']}
        >
          {(p) => (
            <SlugInput
              {...p}
              value={effectiveSlug}
              onValueChange={(v) => {
                setSlugTouched(true);
                setSlug(v);
              }}
            />
          )}
        </Field>
        <Button type="submit" loading={submitting} className="mt-2 w-full">
          {submitting ? 'Criando…' : 'Criar conta e começar'}
        </Button>
      </form>
      <p className="mt-6 text-center text-sm text-stone-600">
        Já tem conta?{' '}
        <Link
          href="/login"
          className="font-semibold text-brand-700 underline-offset-2 hover:underline"
        >
          Entrar
        </Link>
      </p>
    </div>
  );
}
