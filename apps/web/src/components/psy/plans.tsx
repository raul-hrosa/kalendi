'use client';

import type { AvailablePlan, Billing } from '@rhrosa/contracts';
import { useState } from 'react';
import { PageContainer, PageHeader } from '@/components/panel/panel-shell';
import { usePanel } from '@/components/panel/panel-context';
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

const STATUS_LABEL: Record<Billing['status'], string> = {
  TRIAL: 'Em teste grátis',
  ACTIVE: 'Ativa',
  PAST_DUE: 'Pagamento pendente',
  CANCELLED: 'Cancelada',
};

/** Planos, complementos e situação da assinatura. */
export function PlansView() {
  const { timezone } = usePanel();
  const billing = useResource(() => panelApi.billing.get(), []);
  const catalog = useResource(() => panelApi.billing.plans(), []);
  const b = billing.data;

  return (
    <PageContainer>
      <PageHeader
        title="Assinatura"
        description="Escolha o plano, acrescente complementos e acompanhe o teste grátis."
      />

      {(billing.status === 'loading' || catalog.status === 'loading') && <LoadingState />}
      {billing.status === 'error' && !b && (
        <ErrorState message={billing.error} onRetry={billing.retry} />
      )}
      {catalog.status === 'error' && !catalog.data && (
        <ErrorState message={catalog.error} onRetry={catalog.retry} />
      )}

      {b && (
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
      )}

      {b && catalog.data && (
        <PlanPicker
          // Recria a escolha quando a assinatura muda (depois de salvar uma troca).
          key={b.items.map((i) => `${i.key}:${i.startsAt}:${i.endsAt ?? ''}`).join('|')}
          billing={b}
          plans={catalog.data}
          timezone={timezone}
          onChanged={(next) => billing.setData(() => next)}
        />
      )}
    </PageContainer>
  );
}

/** Itens que seguem valendo na próxima cobrança (sem data de saída). */
function forwardKeys(b: Billing, kind: 'PLAN' | 'ADDON'): string[] {
  return b.items.filter((i) => i.kind === kind && i.endsAt === null).map((i) => i.key);
}

function PlanPicker({
  billing: b,
  plans,
  timezone,
  onChanged,
}: {
  billing: Billing;
  plans: AvailablePlan[];
  timezone: string;
  onChanged: (next: Billing) => void;
}) {
  const toast = useToast();
  const active = b.status === 'ACTIVE';
  // O plano que vale a partir da próxima cobrança (o que ficou agendado, se houve downgrade).
  const initialPlan = forwardKeys(b, 'PLAN')[0] ?? b.planKey;
  const initialAddons = forwardKeys(b, 'ADDON');
  const [planKey, setPlanKey] = useState(initialPlan);
  const [addons, setAddons] = useState<string[]>(initialAddons);
  const [busy, setBusy] = useState(false);

  const plan = plans.find((p) => p.key === planKey);
  const accepted = new Set(plan?.addons.map((a) => a.key));
  const chosen = addons.filter((k) => accepted.has(k));

  /** Preço contratado quando o item já existe; senão, o do catálogo. */
  const contracted = (key: string) => b.items.find((i) => i.key === key && i.endsAt === null);
  const total =
    (contracted(planKey)?.priceCents ?? plan?.monthlyPriceCents ?? 0) +
    chosen.reduce(
      (sum, k) =>
        sum +
        (contracted(k)?.priceCents ??
          plan?.addons.find((a) => a.key === k)?.monthlyPriceCents ??
          0),
      0,
    );

  const dirty =
    planKey !== initialPlan ||
    chosen.length !== initialAddons.length ||
    chosen.some((k) => !initialAddons.includes(k));

  function pickPlan(key: string) {
    setPlanKey(key);
    const next = plans.find((p) => p.key === key);
    setAddons((prev) => prev.filter((k) => next?.addons.some((a) => a.key === k)));
  }

  function toggle(key: string) {
    setAddons((prev) => (prev.includes(key) ? prev.filter((k) => k !== key) : [...prev, key]));
  }

  async function submit() {
    setBusy(true);
    try {
      if (active) {
        onChanged(await panelApi.billing.change(planKey, chosen));
        toast.success('Assinatura atualizada.');
      } else {
        const { checkoutUrl } = await panelApi.billing.checkout(planKey, chosen);
        if (!checkoutUrl.startsWith('https://')) throw new Error('invalid');
        window.location.assign(checkoutUrl);
        return;
      }
    } catch (e) {
      toast.error(
        e instanceof Error && e.message === 'invalid'
          ? 'Link de pagamento inválido.'
          : errorMessage(e),
      );
    }
    setBusy(false);
  }

  const scheduled = b.items.filter(
    (i) => i.endsAt !== null || new Date(i.startsAt).getTime() > Date.now(),
  );

  return (
    <>
      <div className="grid gap-6 md:grid-cols-2">
        {plans.map((p) => {
          const selected = p.key === planKey;
          const current = active && forwardKeys(b, 'PLAN').includes(p.key);
          return (
            <button
              key={p.key}
              type="button"
              aria-pressed={selected}
              onClick={() => pickPlan(p.key)}
              className="text-left"
            >
              <Card className={selected ? 'ring-2 ring-brand-600' : undefined}>
                <CardBody className="flex h-full flex-col gap-4">
                  <div className="flex items-center justify-between">
                    <h2 className="text-lg font-semibold text-stone-900">{p.name}</h2>
                    {current && <Badge tone="brand">Seu plano</Badge>}
                  </div>
                  <p>
                    <span className="text-3xl font-semibold tracking-tight text-stone-900">
                      {formatCents(p.monthlyPriceCents)}
                    </span>
                    <span className="text-sm text-stone-500"> /mês</span>
                  </p>
                  {p.description && (
                    <p className="flex flex-1 gap-2 text-sm text-stone-700">
                      <IconCheck className="mt-0.5 size-4 shrink-0 text-brand-600" />
                      {p.description}
                    </p>
                  )}
                </CardBody>
              </Card>
            </button>
          );
        })}
      </div>

      {plan && plan.addons.length > 0 && (
        <Card>
          <CardBody className="flex flex-col gap-3">
            <h2 className="text-base font-semibold text-stone-900">Complementos</h2>
            {plan.addons.map((a) => (
              <label key={a.key} className="flex cursor-pointer items-start gap-3">
                <input
                  type="checkbox"
                  className="mt-1 size-4 accent-brand-600"
                  checked={chosen.includes(a.key)}
                  onChange={() => toggle(a.key)}
                />
                <span className="flex-1">
                  <span className="block text-sm font-medium text-stone-900">{a.name}</span>
                  {a.description && (
                    <span className="block text-sm text-stone-600">{a.description}</span>
                  )}
                </span>
                <span className="text-sm text-stone-700">+ {formatCents(a.monthlyPriceCents)}</span>
              </label>
            ))}
          </CardBody>
        </Card>
      )}

      {scheduled.length > 0 && (
        <Alert tone="info">
          {scheduled.map((i) => (
            <p key={`${i.kind}-${i.key}-${i.startsAt}`}>
              {i.endsAt !== null
                ? `${i.name} sai em ${formatDate(i.endsAt, timezone)}.`
                : `${i.name} começa em ${formatDate(i.startsAt, timezone)}.`}
            </p>
          ))}
        </Alert>
      )}

      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="text-sm text-stone-700">
          Total por mês:{' '}
          <strong className="text-stone-900" data-testid="plan-total">
            {formatCents(total)}
          </strong>
        </p>
        <Button loading={busy} disabled={active && !dirty} onClick={() => void submit()}>
          {active ? 'Salvar alterações' : 'Assinar'}
        </Button>
      </div>
    </>
  );
}
