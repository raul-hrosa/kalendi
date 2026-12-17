'use client';

import Link from 'next/link';
import { useEffect, useState } from 'react';
import { SignupForm } from '@/components/psy/signup-form';
import { Alert, LoadingState } from '@/components/ui/states';
import { panelApi } from '@/lib/panel-api';

/** /cadastro: o formulário só aparece quando o cadastro aberto está ligado; o piloto entra por convite. */
export function SignupEntry() {
  const [open, setOpen] = useState<boolean | null>(null);

  useEffect(() => {
    panelApi.auth
      .signupStatus()
      .then((s) => setOpen(s.enabled))
      .catch(() => setOpen(false));
  }, []);

  if (open === null) return <LoadingState />;
  if (open) return <SignupForm />;
  return (
    <div className="flex flex-col gap-4">
      <h1 className="text-center text-2xl font-semibold tracking-tight text-stone-900">
        Cadastro por convite
      </h1>
      <Alert tone="info">
        Por enquanto, as contas são criadas pela nossa equipe. Se você é uma psicóloga parceira, o
        convite chega por e-mail; use o link dele para escolher a sua senha.
      </Alert>
      <Link
        href="/login"
        className="text-sm font-semibold text-brand-700 underline-offset-2 hover:underline"
      >
        Já tenho conta: entrar
      </Link>
    </div>
  );
}
