'use client';

import { forgotPasswordRequestSchema } from '@rhrosa/contracts';
import Link from 'next/link';
import { useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/button';
import { Field, Input } from '@/components/ui/field';
import { Alert } from '@/components/ui/states';
import { errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';

/** A resposta é sempre a mesma: a tela nunca diz se o e-mail tem conta. */
export function ForgotPasswordForm() {
  const [email, setEmail] = useState('');
  const [fieldError, setFieldError] = useState<string | undefined>();
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [done, setDone] = useState(false);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    const parsed = forgotPasswordRequestSchema.safeParse({ email });
    if (!parsed.success) {
      setFieldError(email.trim() ? 'E-mail inválido' : 'Informe o e-mail');
      return;
    }
    setFieldError(undefined);
    setSubmitting(true);
    try {
      await panelApi.auth.forgotPassword(parsed.data);
      setDone(true);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div>
      <h1 className="text-2xl font-semibold tracking-tight text-stone-900">Esqueci minha senha</h1>
      {done ? (
        <div className="mt-6 flex flex-col gap-4">
          <Alert tone="success">
            Se houver uma conta com este e-mail, enviamos um link para criar uma senha nova. Ele vale por 1 hora.
          </Alert>
          <p className="text-sm text-stone-600">Não chegou? Veja a caixa de spam ou peça de novo em alguns minutos.</p>
        </div>
      ) : (
        <>
          <p className="mt-1 text-sm text-stone-600">Informe o e-mail da sua conta e enviaremos um link.</p>
          <form onSubmit={onSubmit} noValidate className="mt-6 flex flex-col gap-4">
            {error && <Alert tone="danger">{error}</Alert>}
            <Field label="E-mail" error={fieldError}>
              {(p) => (
                <Input
                  {...p}
                  type="email"
                  autoComplete="email"
                  inputMode="email"
                  autoFocus
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="voce@empresa.com.br"
                />
              )}
            </Field>
            <Button type="submit" loading={submitting} className="mt-2 w-full">
              {submitting ? 'Enviando…' : 'Enviar o link'}
            </Button>
          </form>
        </>
      )}
      <p className="mt-6 text-center text-sm text-stone-600">
        <Link href="/login" className="font-semibold text-brand-700 underline-offset-2 hover:underline">
          Voltar para entrar
        </Link>
      </p>
    </div>
  );
}
