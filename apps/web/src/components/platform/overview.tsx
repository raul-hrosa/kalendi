'use client';

import Link from 'next/link';
import { platformApi } from './api';
import { errorMessage, StatusBadge, useLoader } from './labels';
import { PageHeader } from './shell';
import { Badge, Button, Card, EmptyState, ErrorState, fmtNumber, Loading, Stat } from './ui';

const REASON_TONE = {
  NO_ACTIVITY: 'slate',
  SUSPENDED: 'amber',
} as const;

/** Visão geral da plataforma (spec 16.3). */
export function PlatformOverviewPage() {
  const { data, error, loading, reload } = useLoader(() => platformApi.overview(), []);

  return (
    <>
      <PageHeader
        title="Visão geral"
        description="Todas as psicólogas atendidas pela Visão Psi."
        actions={
          <>
            <Button variant="secondary" onClick={reload} loading={loading && Boolean(data)}>
              Atualizar
            </Button>
            <Link
              href="/platform/empresas/nova"
              className="inline-flex items-center rounded-md bg-brand-600 px-4 py-2 text-sm font-medium text-white hover:bg-brand-700"
            >
              Nova empresa
            </Link>
          </>
        }
      />
      {error && !data ? (
        <ErrorState message={errorMessage(error)} onRetry={reload} />
      ) : !data ? (
        <Loading />
      ) : (
        <div className="flex flex-col gap-6">
          <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
            <Stat
              label="Empresas ativas"
              value={fmtNumber(data.tenants.active)}
              hint={`${data.tenants.suspended} suspensas · ${data.tenants.archived} arquivadas`}
            />
            <Stat label="Sessões marcadas (30 dias)" value={fmtNumber(data.appointments30d)} />
          </div>

          <Card
            title="Precisam de atenção"
            description="Empresas suspensas ou sem nenhuma sessão marcada há mais de 14 dias."
          >
            {data.attention.length === 0 ? (
              <EmptyState title="Tudo em ordem">
                Nenhuma empresa precisa de atenção agora.
              </EmptyState>
            ) : (
              <ul className="divide-y divide-slate-100">
                {data.attention.map((item) => (
                  <li
                    key={item.tenant.id}
                    className="flex flex-col gap-2 py-3 sm:flex-row sm:items-center"
                  >
                    <div className="flex min-w-0 items-center gap-2 sm:w-64">
                      <Link
                        href={`/platform/empresas/${item.tenant.id}`}
                        className="truncate font-medium text-brand-700 hover:underline"
                      >
                        {item.tenant.name}
                      </Link>
                      {item.tenant.status !== 'ACTIVE' && (
                        <StatusBadge status={item.tenant.status} />
                      )}
                    </div>
                    <div className="flex flex-wrap gap-1.5">
                      {item.reasons
                        .filter((r) => r.kind !== 'SUSPENDED')
                        .map((r) => (
                          <Badge key={r.kind} tone={REASON_TONE[r.kind]}>
                            {r.message}
                          </Badge>
                        ))}
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </Card>
        </div>
      )}
    </>
  );
}
