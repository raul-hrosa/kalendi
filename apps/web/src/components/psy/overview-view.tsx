'use client';

import Link from 'next/link';
import { PageContainer, PageHeader } from '@/components/panel/panel-shell';
import { usePanel } from '@/components/panel/panel-context';
import { Button } from '@/components/ui/button';
import { Card, CardBody, CardHeader } from '@/components/ui/card';
import { IconCalendar } from '@/components/ui/icons';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/states';
import { useResource } from '@/hooks/use-resource';
import { addDays, formatLocalDate, localDateOf } from '@/lib/format';
import { panelApi } from '@/lib/panel-api';
import { FinanceBar } from './finance-bar';
import { KpiTile } from './kpi-tile';
import { formatCents } from './money';
import { SessionRow } from './session-row';
import { WeeklyChart } from './weekly-chart';

/** Segunda-feira da semana de uma data local. */
function mondayOf(localDate: string): string {
  const iso = new Date(`${localDate}T12:00:00Z`).getUTCDay() || 7;
  return addDays(localDate, -(iso - 1));
}

/** Visão geral do psicólogo: indicadores, gráfico semanal, hoje, próximas e financeiro do mês. */
export function OverviewView() {
  const { session, timezone } = usePanel();
  const overview = useResource(() => panelApi.overview(), []);
  const today = localDateOf(new Date(), timezone);
  const firstName = session.user.name.split(' ')[0];

  const header = (
    <PageHeader
      title={`Olá, ${firstName}`}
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

  return (
    <PageContainer>
      {header}

      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <KpiTile
          label="Sessões hoje"
          value={o.kpis.sessionsToday}
          hint={o.kpis.sessionsToday === 0 ? 'Dia livre' : undefined}
        />
        <KpiTile
          label="Sessões na semana"
          value={o.kpis.sessionsThisWeek}
          hint={
            diff === 0
              ? 'Igual à semana passada'
              : `${diff > 0 ? '+' : ''}${diff} em relação à semana passada`
          }
          tone={diff > 0 ? 'good' : diff < 0 ? 'bad' : 'neutral'}
        />
        <KpiTile
          label="Comparecimento"
          value={`${att.percent}%`}
          hint={att.total === 0 ? 'Últimos 30 dias, sem histórico' : `Últimos 30 dias · ${att.noShows} faltas`}
        />
        <KpiTile
          label="A receber"
          value={formatCents(o.kpis.receivable.cents)}
          hint={`${o.kpis.receivable.count} sessões realizadas sem pagamento`}
          tone={o.kpis.receivable.count > 0 ? 'bad' : 'neutral'}
        />
      </div>

      {o.pendingRequests.count > 0 && (
        <Card className="border-amber-200 bg-amber-50">
          <CardHeader
            title={`${o.pendingRequests.count} ${o.pendingRequests.count === 1 ? 'pedido aguarda' : 'pedidos aguardam'} sua decisão`}
            description="Pedidos feitos pelo seu link público. O horário fica reservado por 48 horas."
            actions={
              <Link href="/painel/pedidos">
                <Button size="sm">Ver pedidos</Button>
              </Link>
            }
          />
          <CardBody>
            <ul className="divide-y divide-amber-100">
              {o.pendingRequests.items.map((a) => (
                <SessionRow key={a.id} appointment={a} timezone={timezone} showDay />
              ))}
            </ul>
          </CardBody>
        </Card>
      )}

      <div className="grid gap-6 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <CardHeader title="Sessões por semana" description="Realizadas e agendadas, por semana" />
          <CardBody>
            <WeeklyChart weeks={o.weekly} currentWeekStart={mondayOf(today)} />
          </CardBody>
        </Card>
        <Card>
          <CardHeader title="Hoje" />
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
      </div>

      <div className="grid gap-6 lg:grid-cols-3">
        <Card className="lg:col-span-1">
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
        <Card className="lg:col-span-2">
          <CardHeader title="Financeiro do mês" description={o.finance.month.split('-').reverse().join('/')} />
          <CardBody>
            <FinanceBar finance={o.finance} />
          </CardBody>
        </Card>
      </div>
    </PageContainer>
  );
}
