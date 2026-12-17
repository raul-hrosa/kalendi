'use client';

import type { Billing } from '@rhrosa/contracts';
import { useState } from 'react';
import { PageContainer, PageHeader } from '@/components/panel/panel-shell';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardBody } from '@/components/ui/card';
import { IconCheck } from '@/components/ui/icons';
import { Alert, ErrorState, LoadingState } from '@/components/ui/states';
import { useToast } from '@/components/ui/toast';
import { useResource } from '@/hooks/use-resource';
import { formatDate } from '@/lib/format';
import { errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';
import { formatCents } from './money';
import { usePanel } from '@/components/panel/panel-context';

const STATUS_LABEL: Record<Billing['status'], string> = {
  TRIAL: 'Em teste grátis',
  ACTIVE: 'Ativa',
  PAST_DUE: 'Pagamento pendente',
  CANCELLED: 'Cancelada',
};

/** Planos e situação da assinatura; o botão abre o checkout do Asaas. */
export function PlansView() {
  const { timezone } = usePanel();
  const toast = useToast();
  const billing = useResource(() => panelApi.billing.get(), []);
  const catalog = useResource(() => panelApi.billing.plans(), []);
  const [busy, setBusy] = useState<string | null>(null);

  async function choose(planKey: string) {
    setBusy(planKey);
    try {
      const { checkoutUrl } = await panelApi.billing.checkout(planKey);
      if (!checkoutUrl.startsWith('https://')) throw new Error('invalid');
      window.location.assign(checkoutUrl);
    } catch (e) {
      toast.error(
        e instanceof Error && e.message === 'invalid'
          ? 'Link de pagamento inválido.'
          : errorMessage(e),
      );
      setBusy(null);
    }
  }

  const b = billing.data;

  return (
    <PageContainer>
      <PageHeader title="Assinatura" description="Escolha o plano e acompanhe o teste grátis." />

      {billing.status === 'loading' && <LoadingState />}
      {billing.status === 'error' && !b && (
        <ErrorState message={billing.error} onRetry={billing.retry} />
      )}

      {b && (
        <>
          <Alert tone={b.readOnly ? 'warning' : 'info'}>
            <strong>{STATUS_LABEL[b.status]}.</strong>{' '}
            {b.status === 'TRIAL' &&
              (b.daysLeft > 0
                ? `Faltam ${b.daysLeft} ${b.daysLeft === 1 ? 'dia' : 'dias'} de teste (até ${formatDate(b.trialEndsAt, timezone)}).`
                : 'O teste grátis terminou.')}
            {b.status === 'ACTIVE' &&
              b.currentPeriodEnd &&
              `Próxima renovação em ${formatDate(b.currentPeriodEnd, timezone)}.`}
            {b.status !== 'ACTIVE' &&
              b.courtesyUntil &&
              new Date(b.courtesyUntil).getTime() > Date.now() &&
              ` Acesso de cortesia até ${formatDate(b.courtesyUntil, timezone)}.`}
            {b.readOnly && ' Você ainda vê seus dados, mas só poderá alterar depois de assinar.'}
          </Alert>

          {catalog.status === 'error' && !catalog.data && (
            <ErrorState message={catalog.error} onRetry={catalog.retry} />
          )}
          <div className="grid gap-6 md:grid-cols-2">
            {(catalog.data ?? []).map((plan) => {
              const current = b.planKey === plan.key && b.status === 'ACTIVE';
              return (
                <Card key={plan.key} className={current ? 'ring-2 ring-brand-600' : undefined}>
                  <CardBody className="flex h-full flex-col gap-4">
                    <div className="flex items-center justify-between">
                      <h2 className="text-lg font-semibold text-stone-900">{plan.name}</h2>
                      {current && <Badge tone="brand">Seu plano</Badge>}
                    </div>
                    <p>
                      <span className="text-3xl font-semibold tracking-tight text-stone-900">
                        {formatCents(plan.monthlyPriceCents)}
                      </span>
                      <span className="text-sm text-stone-500"> /mês</span>
                    </p>
                    {plan.description && (
                      <p className="flex flex-1 gap-2 text-sm text-stone-700">
                        <IconCheck className="mt-0.5 size-4 shrink-0 text-brand-600" />
                        {plan.description}
                      </p>
                    )}
                    <Button
                      variant={current ? 'secondary' : 'primary'}
                      disabled={current}
                      loading={busy === plan.key}
                      onClick={() => void choose(plan.key)}
                    >
                      {current ? 'Plano atual' : 'Assinar'}
                    </Button>
                  </CardBody>
                </Card>
              );
            })}
          </div>
        </>
      )}
    </PageContainer>
  );
}
