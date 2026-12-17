'use client';

import { PSYCHOLOGIST_PLANS, type Billing, type PlanKey } from '@rhrosa/contracts';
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

const FEATURES: Record<PlanKey, { included: string[]; soon?: string[] }> = {
  BASIC: {
    included: [
      'Cadastro de pacientes',
      'Agenda semanal com atendimentos recorrentes e remarcação',
      'Controle de pagamento por sessão',
      'Link público para o paciente pedir horário',
    ],
  },
  COMPLETE: {
    included: [
      'Tudo do plano Básico',
      'Lembretes e avisos por WhatsApp',
      `${PSYCHOLOGIST_PLANS.COMPLETE.includedMessages} mensagens por mês incluídas`,
    ],
    soon: ['Disponível em breve: o WhatsApp entra na próxima entrega.'],
  },
};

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
  const [busy, setBusy] = useState<PlanKey | null>(null);

  async function choose(planKey: PlanKey) {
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

          <div className="grid gap-6 md:grid-cols-2">
            {(['BASIC', 'COMPLETE'] as const).map((key) => {
              const plan = PSYCHOLOGIST_PLANS[key];
              const current = b.planKey === key && b.status === 'ACTIVE';
              const unavailable = key === 'COMPLETE';
              return (
                <Card key={key} className={current ? 'ring-2 ring-brand-600' : undefined}>
                  <CardBody className="flex h-full flex-col gap-4">
                    <div className="flex items-center justify-between">
                      <h2 className="text-lg font-semibold text-stone-900">{plan.label}</h2>
                      {current && <Badge tone="brand">Seu plano</Badge>}
                    </div>
                    <p>
                      <span className="text-3xl font-semibold tracking-tight text-stone-900">
                        {formatCents(plan.monthlyPriceCents)}
                      </span>
                      <span className="text-sm text-stone-500"> /mês</span>
                    </p>
                    <ul className="flex flex-1 flex-col gap-2 text-sm text-stone-700">
                      {FEATURES[key].included.map((f) => (
                        <li key={f} className="flex gap-2">
                          <IconCheck className="mt-0.5 size-4 shrink-0 text-brand-600" />
                          {f}
                        </li>
                      ))}
                      {FEATURES[key].soon?.map((f) => (
                        <li key={f} className="text-xs text-stone-500">
                          {f}
                        </li>
                      ))}
                    </ul>
                    <Button
                      variant={current ? 'secondary' : 'primary'}
                      disabled={current || unavailable}
                      loading={busy === key}
                      onClick={() => void choose(key)}
                    >
                      {current ? 'Plano atual' : unavailable ? 'Em breve' : 'Assinar'}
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
