'use client';

import { useRouter } from 'next/navigation';
import { useEffect, useRef, useState } from 'react';
import { LoadingState, Alert } from '@/components/ui/states';
import { publicApi } from '@/lib/public-api';
import { AccessLinkForm } from './access-link-form';
import { PublicShell } from './public-shell';

/** Troca o token do e-mail por uma sessão. O link vale uma vez só e por 15 minutos. */
export function PatientAccess({ slug, token }: { slug: string; token: string }) {
  const router = useRouter();
  const [failed, setFailed] = useState(!token);
  const started = useRef(false);

  useEffect(() => {
    if (!token || started.current) return;
    started.current = true; // o modo estrito do React roda o efeito duas vezes; o token só serve uma
    publicApi
      .exchange(token)
      .then((r) => router.replace(`/agenda/${encodeURIComponent(r.slug)}/minha-agenda`))
      .catch(() => setFailed(true));
  }, [token, router]);

  if (!failed) {
    return (
      <PublicShell title="Entrando…">
        <LoadingState label="Abrindo a sua agenda…" />
      </PublicShell>
    );
  }
  return (
    <PublicShell title="Este link não vale mais" subtitle="Cada link vale por 15 minutos e só pode ser usado uma vez.">
      <div className="flex flex-col gap-4">
        <Alert tone="warning">Peça um novo link abaixo para ver as suas sessões.</Alert>
        <AccessLinkForm slug={slug} />
      </div>
    </PublicShell>
  );
}
