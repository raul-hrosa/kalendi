'use client';

import type { AppointmentView } from '@rhrosa/contracts';
import { useMemo, useState } from 'react';
import { NewAppointmentDialog } from '@/components/appointments/new-appointment-dialog';
import { usePanel } from '@/components/panel/panel-context';
import { PageContainer, PageHeader } from '@/components/panel/panel-shell';
import { Button, IconButton } from '@/components/ui/button';
import { IconChevronLeft, IconChevronRight, IconPlus } from '@/components/ui/icons';
import { ErrorState, LoadingState } from '@/components/ui/states';
import { useResource } from '@/hooks/use-resource';
import { addDays, formatLocalDate, localDateOf } from '@/lib/format';
import { panelApi } from '@/lib/panel-api';
import { SeriesDialog } from './series-dialog';
import { SessionPanel } from './session-panel';
import { WeekCalendar } from './week-calendar';

/** Segunda-feira da semana de uma data local. */
function mondayOf(localDate: string): string {
  const iso = new Date(`${localDate}T12:00:00Z`).getUTCDay() || 7;
  return addDays(localDate, -(iso - 1));
}

/** Agenda semanal do psicólogo com detalhe e ações da sessão ao lado. */
export function AgendaView() {
  const { timezone } = usePanel();
  const today = localDateOf(new Date(), timezone);
  const [weekStart, setWeekStart] = useState(() => mondayOf(today));
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [creatingSession, setCreatingSession] = useState(false);
  const [creatingSeries, setCreatingSeries] = useState(false);

  const week = useResource(
    () => panelApi.appointments.list({ from: weekStart, to: addDays(weekStart, 6), limit: 500 }),
    [weekStart],
  );
  const services = useResource(() => panelApi.services.list(), []);
  const priceCents = Math.round(Number(services.data?.items.find((s) => s.active)?.price ?? 0) * 100);

  const visible = useMemo(
    () => (week.data?.items ?? []).filter((a) => a.status !== 'DECLINED' && a.status !== 'EXPIRED'),
    [week.data],
  );

  const selected = useMemo(
    () => visible.find((a) => a.id === selectedId) ?? null,
    [visible, selectedId],
  );

  const replace = (updated: AppointmentView) =>
    week.setData((prev) => ({
      ...prev,
      items: prev.items.map((a) => (a.id === updated.id ? updated : a)),
    }));

  const weekEnd = addDays(weekStart, 4);

  return (
    <PageContainer className="max-w-[88rem]">
      <PageHeader
        title="Agenda"
        description={`${formatLocalDate(weekStart, { short: true })} a ${formatLocalDate(weekEnd, { short: true, year: true })}`}
        actions={
          <>
            <div className="flex items-center gap-1">
              <IconButton label="Semana anterior" onClick={() => setWeekStart((w) => addDays(w, -7))}>
                <IconChevronLeft className="size-5" />
              </IconButton>
              <Button variant="secondary" size="sm" onClick={() => setWeekStart(mondayOf(today))}>
                Hoje
              </Button>
              <IconButton label="Próxima semana" onClick={() => setWeekStart((w) => addDays(w, 7))}>
                <IconChevronRight className="size-5" />
              </IconButton>
            </div>
            <Button variant="secondary" onClick={() => setCreatingSession(true)}>
              Nova sessão
            </Button>
            <Button icon={<IconPlus className="size-4" />} onClick={() => setCreatingSeries(true)}>
              Atendimento recorrente
            </Button>
          </>
        }
      />

      {week.status === 'loading' && <LoadingState label="Carregando a semana…" />}
      {week.status === 'error' && !week.data && <ErrorState message={week.error} onRetry={week.retry} />}
      {week.data && (
        <div className="grid items-start gap-6 xl:grid-cols-[minmax(0,1fr)_22rem]">
          <WeekCalendar
            appointments={visible}
            weekStart={weekStart}
            timezone={timezone}
            selectedId={selectedId}
            onSelect={setSelectedId}
          />
          {selected ? (
            <SessionPanel
              key={selected.id}
              appointment={selected}
              timezone={timezone}
              priceCents={priceCents}
              onChange={replace}
              onClose={() => setSelectedId(null)}
            />
          ) : (
            <div className="rounded-xl border border-dashed border-stone-300 p-6 text-center text-sm text-stone-500">
              Escolha uma sessão na agenda para ver os detalhes e as ações.
            </div>
          )}
        </div>
      )}

      <NewAppointmentDialog
        open={creatingSession}
        onClose={() => setCreatingSession(false)}
        onCreated={() => {
          setCreatingSession(false);
          void week.reload();
        }}
      />
      <SeriesDialog
        open={creatingSeries}
        onClose={() => setCreatingSeries(false)}
        onCreated={() => void week.reload()}
      />
    </PageContainer>
  );
}
