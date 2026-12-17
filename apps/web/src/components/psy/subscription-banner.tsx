'use client';

import Link from 'next/link';
import { formatDate } from '@/lib/format';
import { usePanel } from '@/components/panel/panel-context';
import { useResource } from '@/hooks/use-resource';
import { panelApi } from '@/lib/panel-api';

/** Faixa do painel do psicólogo: dias de teste restantes ou pagamento pendente. */
export function SubscriptionBanner() {
  const { tenant, session, timezone } = usePanel();
  const enabled = tenant.businessType === 'PSYCHOLOGIST' && !session.supportSession;
  const billing = useResource(
    () => (enabled ? panelApi.billing.get() : Promise.resolve(null)),
    [enabled],
  );
  const b = billing.data;
  if (!enabled || !b) return null;

  let message: string | null = null;
  let tone = 'border-sky-200 bg-sky-50 text-sky-900';
  if (b.readOnly) {
    message =
      b.status === 'TRIAL'
        ? 'Seu teste grátis terminou. Você só consegue consultar até assinar.'
        : 'Assinatura pendente. Você só consegue consultar até regularizar.';
    tone = 'border-amber-300 bg-amber-50 text-amber-950';
  } else if (b.status === 'TRIAL' && b.daysLeft > 0) {
    message = `Faltam ${b.daysLeft} ${b.daysLeft === 1 ? 'dia' : 'dias'} de teste grátis.`;
  } else if (
    b.status !== 'ACTIVE' &&
    b.courtesyUntil &&
    new Date(b.courtesyUntil).getTime() > Date.now()
  ) {
    message = `Seu acesso é uma cortesia até ${formatDate(b.courtesyUntil, timezone)}.`;
  }
  if (!message) return null;

  return (
    <div
      role="status"
      className={`flex flex-wrap items-center gap-x-3 gap-y-1 border-b px-3 py-2 text-sm sm:px-5 ${tone}`}
    >
      <span className="min-w-0 flex-1">{message}</span>
      <Link href="/painel/assinatura" className="font-semibold underline underline-offset-2">
        {b.readOnly ? 'Assinar agora' : 'Ver planos'}
      </Link>
    </div>
  );
}
