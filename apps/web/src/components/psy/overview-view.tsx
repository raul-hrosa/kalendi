'use client';

import Link from 'next/link';
import { PageContainer, PageHeader } from '@/components/panel/panel-shell';
import { usePanel } from '@/components/panel/panel-context';
import { Button } from '@/components/ui/button';
import { Badge } from '@/components/ui/badge';
import { Card, CardBody, CardHeader } from '@/components/ui/card';
import { IconCalendar, IconCheck, IconUsers, IconWallet } from '@/components/ui/icons';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/states';
import { useResource } from '@/hooks/use-resource';
import { addDays, contactLabel, formatLocalDate, formatShortDay, formatTime, initials, localDateOf } from '@/lib/format';
import { panelApi } from '@/lib/panel-api';
import { FinanceBar } from './finance-bar';
import { KpiTile } from './kpi-tile';
import { formatCents } from './money';
import { SessionRow, avatarTone } from './session-row';
import { WeeklyChart } from './weekly-chart';

/** Segunda-feira da semana de uma data local. */
function mondayOf(localDate: string): string {
  const iso = new Date(`${localDate}T12:00:00Z`).getUTCDay() || 7;
  return addDays(localDate, -(iso - 1));
}

/** "Bom dia", "Boa tarde" ou "Boa noite" pela hora no fuso do consultório. */
function greeting(timezone: string): string {
  const hour = Number(
    new Intl.DateTimeFormat('pt-BR', { hour: 'numeric', hour12: false, timeZone: timezone }).format(new Date()),
  );
  if (hour < 12) return 'Bom dia';
  if (hour < 18) return 'Boa tarde';
  return 'Boa noite';
}

/** Visão geral do psicólogo: indicadores, gráfico semanal, hoje, próximas e financeiro do mês. */
export function OverviewView() {
  const { session, timezone } = usePanel();
  const overview = useResource(() => panelApi.overview(), []);
  const today = localDateOf(new Date(), timezone);
  const firstName = session.user.name.split(' ')[0];

  const header = (
    <PageHeader
      title={`${greeting(timezone)}, ${firstName}`}
      description={formatLocalDate(today, { year: true })}
      actions={
        <Link href="/painel/agenda">
          <Button icon={<IconCalendar className="size-4" />}>Abrir agenda</Button>
        </Link>
      }
    />
  );

  if (overview.status === 'loading') {
    return (
      <PageContainer>
        {header}
        <LoadingState label="Carregando seus indicadores…" />
      </PageContainer>
    );
  }
  if (overview.status === 'error' && !overview.data) {
    return (
      <PageContainer>
        {header}
        <ErrorState message={overview.error} onRetry={overview.retry} />
      </PageContainer>
    );
  }

  const o = overview.data!;
  const diff = o.kpis.sessionsThisWeek - o.kpis.sessionsPrevWeek;
  const att = o.kpis.attendance30d;
  const pending = o.pendingRequests;

  return (
    <PageContainer>
      {header}

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <KpiTile
          tint="lavender"
          icon={<IconCalendar className="size-6" />}
          label="Sessões hoje"
          value={o.kpis.sessionsToday}
          hint={o.kpis.sessionsToday === 0 ? 'Dia livre' : undefined}
        />
        <KpiTile
          tint="sky"
          icon={<IconUsers className="size-6" />}
          label="Sessões na semana"
          value={o.kpis.sessionsThisWeek}
          hint={
            diff === 0
              ? 'Igual à semana passada'
              : `${diff > 0 ? '+' : ''}${diff} vs. semana passada`
          }
          tone={diff > 0 ? 'good' : diff < 0 ? 'bad' : 'neutral'}
        />
        <KpiTile
          tint="mint"
          icon={<IconCheck className="size-6" />}
          label="Comparecimento"
          value={`${att.percent}%`}
          hint={att.total === 0 ? 'Em 30 dias, sem histórico' : `Em 30 dias: ${att.noShows} ${att.noShows === 1 ? 'falta' : 'faltas'}`}
        />
        <KpiTile
          tint="amber"
          icon={<IconWallet className="size-6" />}
          label="A receber"
          value={formatCents(o.kpis.receivable.cents)}
          hint={`${o.kpis.receivable.count} ${o.kpis.receivable.count === 1 ? 'sessão sem pagamento' : 'sessões sem pagamento'}`}
        />
      </div>

      <div className="grid gap-5 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <CardHeader title="Sessões por semana" description="Realizadas e agendadas, por semana" />
          <CardBody>
            <WeeklyChart weeks={o.weekly} currentWeekStart={mondayOf(today)} />
          </CardBody>
        </Card>
        <Card>
          <CardHeader
            title="Pedidos"
            description={pending.count > 0 ? 'Feitos pelo seu link público' : undefined}
            actions={
              pending.count > 0 ? (
                <Badge tone="warning">
                  {pending.count} {pending.count === 1 ? 'novo' : 'novos'}
                </Badge>
              ) : undefined
            }
          />
          <CardBody>
            {pending.count === 0 ? (
              <EmptyState
                className="py-6"
                title="Nenhum pedido novo"
                description="Quando alguém pedir um horário pelo seu link, aparece aqui."
              />
            ) : (
              <div className="flex flex-col gap-4">
                <ul className="flex flex-col gap-3">
                  {pending.items.map((a) => {
                    const name = contactLabel(a.contact);
                    return (
                      <li key={a.id} className="flex items-center gap-3">
                        <span
                          aria-hidden="true"
                          className={`flex size-11 shrink-0 items-center justify-center rounded-full text-sm font-semibold ${avatarTone(name)}`}
                        >
                          {initials(name)}
                        </span>
                        <div className="min-w-0">
                          <p className="truncate text-sm font-semibold text-stone-900">{name}</p>
                          <p className="text-[13px] text-stone-500">
                            {formatShortDay(a.scheduledAt, timezone)}, {formatTime(a.scheduledAt, timezone)},{' '}
                            {a.modality === 'ONLINE' ? 'online' : 'presencial'}
                          </p>
                        </div>
                      </li>
                    );
                  })}
                </ul>
                <Link href="/painel/pedidos">
                  <Button className="w-full">Ver pedidos</Button>
                </Link>
                <p className="text-center text-xs text-stone-500">
                  O horário fica reservado por 48 horas.
                </p>
              </div>
            )}
          </CardBody>
        </Card>
      </div>

      <div className="grid gap-5 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <CardHeader
            title="Hoje"
            actions={
              o.today.length > 0 ? (
                <Badge tone="neutral">
                  {o.today.length} {o.today.length === 1 ? 'sessão' : 'sessões'}
                </Badge>
              ) : undefined
            }
          />
          <CardBody>
            {o.today.length === 0 ? (
              <EmptyState className="py-6" title="Dia livre" description="Nenhuma sessão para hoje." />
            ) : (
              <ul className="divide-y divide-stone-100">
                {o.today.map((a) => (
                  <SessionRow key={a.id} appointment={a} timezone={timezone} />
                ))}
              </ul>
            )}
          </CardBody>
        </Card>
        <Card>
          <CardHeader title="Próximas sessões" />
          <CardBody>
            {o.next.length === 0 ? (
              <EmptyState className="py-6" title="Nada agendado" description="As próximas sessões aparecem aqui." />
            ) : (
              <ul className="divide-y divide-stone-100">
                {o.next.map((a) => (
                  <SessionRow key={a.id} appointment={a} timezone={timezone} showDay />
                ))}
              </ul>
            )}
          </CardBody>
        </Card>
      </div>

      <Card>
        <CardHeader title="Financeiro do mês" description={o.finance.month.split('-').reverse().join('/')} />
        <CardBody>
          <FinanceBar finance={o.finance} />
        </CardBody>
      </Card>
    </PageContainer>
  );
}
