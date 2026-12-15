'use client';

import type { AppointmentView } from '@rhrosa/contracts';
import { useState } from 'react';
import { PageContainer, PageHeader } from '@/components/panel/panel-shell';
import { usePanel } from '@/components/panel/panel-context';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardBody, CardHeader } from '@/components/ui/card';
import { IconWallet } from '@/components/ui/icons';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/states';
import { Table, TBody, Td, Th, THead, Tr } from '@/components/ui/table';
import { Tabs } from '@/components/ui/tabs';
import { useToast } from '@/components/ui/toast';
import { useResource } from '@/hooks/use-resource';
import { contactLabel, formatDateTime, localDateOf } from '@/lib/format';
import { errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';
import { FinanceBar } from './finance-bar';
import { formatCents } from './money';

type Filter = 'all' | 'unpaid' | 'paid';

/** Financeiro: resumo do mês e sessões realizadas, com marcação de pagamento. */
export function FinanceView() {
  const { timezone } = usePanel();
  const toast = useToast();
  const [filter, setFilter] = useState<Filter>('unpaid');
  const [busyId, setBusyId] = useState<string | null>(null);
  const today = localDateOf(new Date(), timezone);

  const overview = useResource(() => panelApi.overview(), []);
  const list = useResource(
    () =>
      panelApi.appointments.list({
        from: '2000-01-01',
        to: today,
        status: ['COMPLETED'],
        paid: filter === 'all' ? undefined : filter === 'paid',
        limit: 200,
      }),
    [filter, today],
  );
  const services = useResource(() => panelApi.services.list(), []);
  const priceCents = Math.round(Number(services.data?.items.find((s) => s.active)?.price ?? 0) * 100);

  async function togglePaid(a: AppointmentView) {
    setBusyId(a.id);
    try {
      await panelApi.appointments.update(a.id, { paid: !a.paid });
      toast.success(a.paid ? 'Pagamento desfeito.' : 'Pagamento registrado.');
      await Promise.all([list.reload(), overview.reload()]);
    } catch (e) {
      toast.error(errorMessage(e));
    } finally {
      setBusyId(null);
    }
  }

  const items = list.data?.items ?? [];
  // Mais recentes primeiro.
  const sorted = [...items].sort((x, y) => y.scheduledAt.localeCompare(x.scheduledAt));
  const o = overview.data;

  return (
    <PageContainer>
      <PageHeader title="Financeiro" description="Sessões realizadas e o que falta receber." />

      <Card>
        <CardHeader
          title="Resumo do mês"
          description={o ? o.finance.month.split('-').reverse().join('/') : undefined}
        />
        <CardBody>
          {overview.status === 'loading' && <LoadingState />}
          {overview.status === 'error' && !o && <ErrorState message={overview.error} onRetry={overview.retry} />}
          {o && <FinanceBar finance={o.finance} />}
        </CardBody>
      </Card>

      <Card>
        <div className="border-b border-stone-100 p-4">
          <Tabs
            label="Filtrar sessões"
            value={filter}
            onChange={setFilter}
            items={[
              { key: 'unpaid', label: 'A receber' },
              { key: 'paid', label: 'Pagas' },
              { key: 'all', label: 'Todas' },
            ]}
          />
        </div>
        {list.status === 'loading' && <LoadingState />}
        {list.status === 'error' && !list.data && <ErrorState message={list.error} onRetry={list.retry} />}
        {list.data && sorted.length === 0 && (
          <EmptyState
            icon={<IconWallet />}
            title={filter === 'unpaid' ? 'Nada a receber' : 'Nenhuma sessão'}
            description={
              filter === 'unpaid'
                ? 'Todas as sessões realizadas estão pagas.'
                : 'As sessões realizadas aparecem aqui.'
            }
          />
        )}
        {sorted.length > 0 && (
          <Table label="Sessões realizadas">
            <THead>
              <tr>
                <Th>Sessão</Th>
                <Th>Paciente</Th>
                <Th className="text-right">Valor</Th>
                <Th>Situação</Th>
                <Th>
                  <span className="sr-only">Ações</span>
                </Th>
              </tr>
            </THead>
            <TBody>
              {sorted.map((a) => (
                <Tr key={a.id}>
                  <Td className="whitespace-nowrap text-stone-700">{formatDateTime(a.scheduledAt, timezone)}</Td>
                  <Td className="font-medium text-stone-900">{contactLabel(a.contact)}</Td>
                  <Td className="text-right tabular-nums">{formatCents(priceCents)}</Td>
                  <Td>
                    <Badge tone={a.paid ? 'success' : 'warning'}>{a.paid ? 'Paga' : 'A receber'}</Badge>
                  </Td>
                  <Td className="text-right">
                    <Button
                      size="sm"
                      variant={a.paid ? 'secondary' : 'primary'}
                      loading={busyId === a.id}
                      onClick={() => void togglePaid(a)}
                    >
                      {a.paid ? 'Desfazer' : 'Marcar como paga'}
                    </Button>
                  </Td>
                </Tr>
              ))}
            </TBody>
          </Table>
        )}
      </Card>
    </PageContainer>
  );
}
