'use client';

import { useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/button';
import { Field, Input } from '@/components/ui/field';
import { Alert } from '@/components/ui/states';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { publicApi } from '@/lib/public-api';

/** Pede o link de acesso da área do paciente. A mensagem é a mesma exista ou não cadastro. */
export function AccessLinkForm({ slug }: { slug: string }) {
  const [email, setEmail] = useState('');
  const [sent, setSent] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    if (!/^\S+@\S+\.\S+$/.test(email.trim())) {
      setError('Informe um e-mail válido.');
      return;
    }
    setBusy(true);
    try {
      await publicApi.requestAccess(slug, email.trim());
      setSent(true);
    } catch (err) {
      setError(
        err instanceof ApiRequestError && err.code === 'RATE_LIMITED'
          ? 'Muitas tentativas. Aguarde um pouco e tente de novo.'
          : errorMessage(err),
      );
    } finally {
      setBusy(false);
    }
  }

  if (sent) {
    return (
      <Alert tone="success">
        Se houver sessões com este e-mail, enviamos um link de acesso. Ele vale por 15 minutos.
      </Alert>
    );
  }
  return (
    <form onSubmit={(e) => void onSubmit(e)} noValidate className="flex flex-col gap-3">
      {error && <Alert tone="danger">{error}</Alert>}
      <Field label="Seu e-mail" hint="Enviaremos um link para ver as suas próximas sessões.">
        {(p) => (
          <Input
            {...p}
            type="email"
            autoComplete="email"
            inputMode="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
          />
        )}
      </Field>
      <Button type="submit" variant="secondary" loading={busy}>
        Receber link de acesso
      </Button>
    </form>
  );
}
