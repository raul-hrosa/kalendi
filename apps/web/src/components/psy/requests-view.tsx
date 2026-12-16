'use client';

import type { AppointmentView } from '@rhrosa/contracts';
import { useState } from 'react';
import { usePanel } from '@/components/panel/panel-context';
import { PageContainer, PageHeader } from '@/components/panel/panel-shell';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardBody } from '@/components/ui/card';
import { ConfirmDialog, Dialog } from '@/components/ui/dialog';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/states';
import { useToast } from '@/components/ui/toast';
import { useResource } from '@/hooks/use-resource';
import { notifyRequestsChanged } from '@/hooks/use-pending-requests';
import { contactLabel, formatLongDay, formatPhone, formatTime } from '@/lib/format';
import { errorMessage } from '@/lib/http';
import { UrlInput } from '@/components/ui/inputs';
import { panelApi } from '@/lib/panel-api';
import { check } from '@/lib/validate';

/** O pedido expira 48 horas depois de feito (spec 5.4). */
const TTL_MS = 48 * 60 * 60 * 1000;

function timeLeft(createdAt: string, now = Date.now()): string {
  const ms = new Date(createdAt).getTime() + TTL_MS - now;
  if (ms <= 0) return 'Expira em instantes';
  const hours = Math.floor(ms / 3_600_000);
  if (hours >= 1) return `Expira em ${hours} h`;
  return `Expira em ${Math.max(1, Math.round(ms / 60_000))} min`;
}

/** Pedidos de sessão feitos pelo link público, aguardando aprovar ou recusar. */
export function RequestsView() {
  const { timezone } = usePanel();
  const toast = useToast();
  const list = useResource(
    () => panelApi.appointments.list({ status: ['PENDING'], limit: 100 }),
    [],
  );
  const [approving, setApproving] = useState<AppointmentView | null>(null);
  const [declining, setDeclining] = useState<AppointmentView | null>(null);
  const [meetUrl, setMeetUrl] = useState('');
  const [busy, setBusy] = useState(false);

  function removeLocal(id: string) {
    list.setData((prev) => ({ ...prev, items: prev.items.filter((a) => a.id !== id) }));
    notifyRequestsChanged();
  }

  async function approve(a: AppointmentView, url?: string) {
    setBusy(true);
    try {
      await panelApi.appointments.approve(a.id, url ? { meetUrl: url } : {});
      removeLocal(a.id);
      toast.success('Pedido aprovado. O paciente foi avisado por e-mail.');
      setApproving(null);
    } catch (e) {
      toast.error(errorMessage(e));
      void list.reload();
    } finally {
      setBusy(false);
    }
  }

  const items = list.data?.items ?? [];

  return (
    <PageContainer>
      <PageHeader
        title="Pedidos"
        description="Sessões pedidas pelo seu link público. O horário fica reservado até você decidir."
      />
      {list.status === 'loading' && <LoadingState label="Carregando pedidos…" />}
      {list.status === 'error' && !list.data && <ErrorState message={list.error} onRetry={list.retry} />}
      {list.data && items.length === 0 && (
        <Card>
          <CardBody>
            <EmptyState
              title="Nenhum pedido aguardando"
              description="Quando um paciente pedir uma sessão pelo seu link, ela aparece aqui."
            />
          </CardBody>
        </Card>
      )}
      {items.length > 0 && (
        <ul className="grid items-start gap-3 xl:grid-cols-2">
          {items.map((a) => (
            <li key={a.id}>
              <Card>
                <CardBody className="flex flex-wrap items-center gap-4">
                  <div className="min-w-0 flex-1">
                    <p className="truncate font-semibold text-stone-900">{contactLabel(a.contact)}</p>
                    <p className="text-sm text-stone-600">{formatPhone(a.contact.phone)}</p>
                    <p className="mt-1 text-sm text-stone-800">
                      {formatLongDay(a.scheduledAt, timezone)}, {formatTime(a.scheduledAt, timezone)} ·{' '}
                      {a.modality === 'ONLINE' ? 'Online' : 'Presencial'}
                    </p>
                  </div>
                  <Badge tone="warning">{timeLeft(a.createdAt)}</Badge>
                  <div className="flex gap-2">
                    <Button
                      size="sm"
                      disabled={busy}
                      onClick={() => {
                        if (a.modality === 'ONLINE') {
                          setMeetUrl(a.meetUrl ?? '');
                          setApproving(a);
                        } else void approve(a);
                      }}
                    >
                      Aprovar
                    </Button>
                    <Button size="sm" variant="secondary" disabled={busy} onClick={() => setDeclining(a)}>
                      Recusar
                    </Button>
                  </div>
                </CardBody>
              </Card>
            </li>
          ))}
        </ul>
      )}

      <Dialog
        open={!!approving}
        onClose={() => setApproving(null)}
        busy={busy}
        title="Aprovar sessão online"
        description="Se quiser, cole o link do Meet. Ele vai no e-mail de confirmação do paciente."
        footer={
          <>
            <Button variant="secondary" disabled={busy} onClick={() => setApproving(null)}>
              Voltar
            </Button>
            <Button
              loading={busy}
              disabled={!!check.meetUrl(meetUrl)}
              onClick={() => approving && void approve(approving, meetUrl.trim() || undefined)}
            >
              Aprovar
            </Button>
          </>
        }
      >
        <label htmlFor="approve-meet" className="mb-1.5 block text-sm font-medium text-stone-800">
          Link do Meet (opcional)
        </label>
        <UrlInput
          id="approve-meet"
          value={meetUrl}
          onValueChange={setMeetUrl}
          aria-invalid={check.meetUrl(meetUrl) ? true : undefined}
          aria-describedby={check.meetUrl(meetUrl) ? 'approve-meet-error' : undefined}
          placeholder="https://meet.google.com/…"
        />
        {check.meetUrl(meetUrl) && (
          <p id="approve-meet-error" className="mt-1.5 text-xs font-medium text-red-700">
            {check.meetUrl(meetUrl)}
          </p>
        )}
      </Dialog>

      <ConfirmDialog
        open={!!declining}
        onClose={() => setDeclining(null)}
        danger
        title="Recusar este pedido?"
        description="O horário volta a ficar livre e o paciente é avisado por e-mail."
        confirmLabel="Recusar pedido"
        onConfirm={async () => {
          if (!declining) return;
          try {
            await panelApi.appointments.decline(declining.id);
            removeLocal(declining.id);
            toast.success('Pedido recusado.');
          } catch (e) {
            toast.error(errorMessage(e));
            void list.reload();
          }
          setDeclining(null);
        }}
      />
    </PageContainer>
  );
}
