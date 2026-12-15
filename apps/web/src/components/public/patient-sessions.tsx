'use client';

import type { PatientSessions } from '@rhrosa/contracts';
import { useRouter } from 'next/navigation';
import { useEffect, useState } from 'react';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardBody } from '@/components/ui/card';
import { Alert, EmptyState, LoadingState } from '@/components/ui/states';
import { formatLongDay, formatTime } from '@/lib/format';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { publicApi } from '@/lib/public-api';
import { PublicShell } from './public-shell';

/** Próximas sessões do paciente com este psicólogo. Só leitura. */
export function PatientSessionsView({ slug }: { slug: string }) {
  const router = useRouter();
  const [data, setData] = useState<PatientSessions | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [leaving, setLeaving] = useState(false);

  useEffect(() => {
    publicApi
      .sessions()
      .then(setData)
      .catch((e) => {
        if (e instanceof ApiRequestError && e.status === 401) router.replace(`/agenda/${encodeURIComponent(slug)}`);
        else setError(errorMessage(e));
      });
  }, [slug, router]);

  async function leave() {
    setLeaving(true);
    try {
      await publicApi.logout();
    } finally {
      router.replace(`/agenda/${encodeURIComponent(slug)}`);
    }
  }

  if (error) {
    return (
      <PublicShell title="Minhas sessões">
        <Alert tone="danger">{error}</Alert>
      </PublicShell>
    );
  }
  if (!data) {
    return (
      <PublicShell title="Minhas sessões">
        <LoadingState label="Carregando suas sessões…" />
      </PublicShell>
    );
  }

  return (
    <PublicShell title="Minhas sessões" subtitle={`Com ${data.psychologist.name}`}>
      <div className="flex flex-col gap-4">
        {data.upcoming.length === 0 ? (
          <Card>
            <CardBody>
              <EmptyState title="Nenhuma sessão marcada" description="Quando houver uma próxima sessão, ela aparece aqui." />
            </CardBody>
          </Card>
        ) : (
          <ul className="flex flex-col gap-3">
            {data.upcoming.map((s) => (
              <li key={s.id}>
                <Card>
                  <CardBody className="flex flex-col gap-2">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <p className="font-semibold text-stone-900">
                        {formatLongDay(s.startsAt, data.timezone)}, {formatTime(s.startsAt, data.timezone)}
                      </p>
                      {s.status === 'PENDING' ? (
                        <Badge tone="warning">Aguardando confirmação</Badge>
                      ) : (
                        <Badge tone="success">Confirmada</Badge>
                      )}
                    </div>
                    <p className="text-sm text-stone-600">
                      {s.modality === 'ONLINE' ? 'Online' : 'Presencial'}
                      {s.recurring ? ' · Atendimento semanal' : ''}
                    </p>
                    {s.modality === 'ONLINE' && s.status === 'CONFIRMED' && s.meetUrl && (
                      <a
                        href={s.meetUrl}
                        target="_blank"
                        rel="noreferrer"
                        className="text-sm font-medium text-brand-700 underline-offset-2 hover:underline"
                      >
                        Abrir o link da sessão ↗
                      </a>
                    )}
                  </CardBody>
                </Card>
              </li>
            ))}
          </ul>
        )}
        <p className="text-sm text-stone-600">Para remarcar ou cancelar, fale com o seu psicólogo.</p>
        <div>
          <Button variant="secondary" size="sm" loading={leaving} onClick={() => void leave()}>
            Sair
          </Button>
        </div>
      </div>
    </PublicShell>
  );
}
