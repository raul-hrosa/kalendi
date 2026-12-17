'use client';

import type { AppointmentView } from '@rhrosa/contracts';
import { useState } from 'react';
import { useResource } from '@/hooks/use-resource';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardBody } from '@/components/ui/card';
import { ConfirmDialog } from '@/components/ui/dialog';
import { IconClose } from '@/components/ui/icons';
import { useToast } from '@/components/ui/toast';
import { contactLabel, formatLongDay, formatPhone, formatTime } from '@/lib/format';
import { errorMessage } from '@/lib/http';
import { UrlInput } from '@/components/ui/inputs';
import { panelApi } from '@/lib/panel-api';
import { check } from '@/lib/validate';
import { CancelReasons } from './cancel-reasons';
import { notifyRequestsChanged } from '@/hooks/use-pending-requests';
import { formatMoney } from './money';
import { Input } from '@/components/ui/field';
import { parsePrice, priceText } from '@/lib/price';
import { ReschedulePicker } from './reschedule-picker';
import { STATUS_LABEL, STATUS_TONE } from './session-row';

type Mode = 'idle' | 'reschedule';

/** Detalhe e ações de uma sessão: realizada, faltou, remarcar, não acontecerá, pagamento e link. */
export function SessionPanel({
  appointment,
  timezone,
  onChange,
  onClose,
}: {
  appointment: AppointmentView;
  timezone: string;
  onChange: (updated: AppointmentView) => void;
  onClose: () => void;
}) {
  const toast = useToast();
  const [mode, setMode] = useState<Mode>('idle');
  const [busy, setBusy] = useState(false);
  const [cancelOpen, setCancelOpen] = useState(false);
  const [reason, setReason] = useState('Feriado');
  const [meetUrl, setMeetUrl] = useState(appointment.meetUrl ?? '');
  const [priceInput, setPriceInput] = useState(priceText(appointment.price));

  const a = appointment;
  const meetError = check.meetUrl(meetUrl);
  const parsedPrice = parsePrice(priceInput);
  const priceError = Number.isNaN(parsedPrice) ? 'Use um valor como 150 ou 150,00' : null;
  const canGenerate = a.modality === 'ONLINE' && a.status === 'CONFIRMED' && !a.meetUrl;
  // Só consulta o Google quando o botão pode aparecer.
  const google = useResource(
    () => (canGenerate ? panelApi.google.status() : Promise.resolve(null)),
    [canGenerate, a.id],
  );
  const googleConnected = google.data?.status === 'CONNECTED';
  const confirmed = a.status === 'CONFIRMED';
  const completed = a.status === 'COMPLETED';
  const pending = a.status === 'PENDING';

  async function run(action: () => Promise<AppointmentView>, success: string) {
    setBusy(true);
    try {
      const updated = await action();
      onChange(updated);
      toast.success(success);
    } catch (e) {
      toast.error(errorMessage(e));
    } finally {
      setBusy(false);
    }
  }

  const setStatus = (status: 'CONFIRMED' | 'COMPLETED' | 'NO_SHOW', success: string) =>
    run(() => panelApi.appointments.update(a.id, { status }), success);

  return (
    <Card className="overflow-hidden">
      <div className="flex items-start justify-between gap-3 border-b border-stone-100 px-5 py-4">
        <div className="min-w-0">
          <h2 className="truncate font-semibold text-stone-900">{contactLabel(a.contact)}</h2>
          <p className="text-sm text-stone-500">{formatPhone(a.contact.phone)}</p>
        </div>
        <button
          type="button"
          onClick={onClose}
          aria-label="Fechar detalhes"
          className="rounded-lg p-1.5 text-stone-500 hover:bg-stone-100 focus-visible:outline-2 focus-visible:outline-brand-600"
        >
          <IconClose className="size-5" />
        </button>
      </div>
      <CardBody className="flex flex-col gap-4">
        <dl className="grid grid-cols-2 gap-x-3 gap-y-2 text-sm">
          <dt className="text-stone-500">Quando</dt>
          <dd className="font-medium text-stone-900">
            {formatLongDay(a.scheduledAt, timezone)}, {formatTime(a.scheduledAt, timezone)}
          </dd>
          <dt className="text-stone-500">Situação</dt>
          <dd>
            <Badge tone={STATUS_TONE[a.status]}>{STATUS_LABEL[a.status]}</Badge>
          </dd>
          <dt className="text-stone-500">Modalidade</dt>
          <dd className="font-medium text-stone-900">
            {a.modality === 'ONLINE' ? 'Online' : 'Presencial'}
          </dd>
          <dt className="text-stone-500">Recorrência</dt>
          <dd className="font-medium text-stone-900">
            {a.seriesId ? 'Atendimento semanal' : 'Sessão avulsa'}
          </dd>
          {a.status !== 'CANCELLED' && a.status !== 'DECLINED' && (
            <>
              <dt className="text-stone-500">Valor</dt>
              <dd className="font-medium text-stone-900">
                {formatMoney(a.price)}
                {a.priceSource && a.priceSource !== 'SERVICE' && (
                  <span className="ml-1.5 text-xs font-normal text-stone-500">
                    ({a.priceSource === 'SESSION' ? 'desta sessão' : 'combinado com o paciente'})
                  </span>
                )}
              </dd>
            </>
          )}
          {completed && (
            <>
              <dt className="text-stone-500">Pagamento</dt>
              <dd>
                <Badge tone={a.paid ? 'success' : 'warning'}>
                  {a.paid ? 'Pago' : `A receber ${formatMoney(a.price)}`}
                </Badge>
              </dd>
            </>
          )}
          {a.status === 'CANCELLED' && a.cancelReason && (
            <>
              <dt className="text-stone-500">Motivo</dt>
              <dd className="font-medium text-stone-900">{a.cancelReason}</dd>
            </>
          )}
        </dl>

        {(confirmed || completed) && (
          <div className="flex flex-col gap-1.5">
            <label htmlFor="session-price" className="text-sm font-medium text-stone-800">
              Valor desta sessão (R$)
            </label>
            <div className="flex gap-2">
              <Input
                id="session-price"
                inputMode="decimal"
                value={priceInput}
                onChange={(e) => setPriceInput(e.target.value)}
                aria-invalid={priceError ? true : undefined}
                aria-describedby={priceError ? 'session-price-error' : undefined}
                className="min-w-0 flex-1"
              />
              <Button
                variant="secondary"
                size="sm"
                loading={busy}
                disabled={!!priceError || parsedPrice === a.price || parsedPrice === null}
                onClick={() =>
                  void run(
                    () => panelApi.appointments.update(a.id, { price: parsedPrice }),
                    'Valor da sessão salvo.',
                  )
                }
              >
                Salvar
              </Button>
              {a.priceSource === 'SESSION' && !completed && (
                <Button
                  variant="ghost"
                  size="sm"
                  loading={busy}
                  onClick={() =>
                    void run(
                      () => panelApi.appointments.update(a.id, { price: null }),
                      'Valor padrão restaurado.',
                    )
                  }
                >
                  Usar o padrão
                </Button>
              )}
            </div>
            {priceError && (
              <p id="session-price-error" className="text-xs font-medium text-red-700">
                {priceError}
              </p>
            )}
            <p className="text-xs text-stone-500">
              {completed
                ? 'O valor fica gravado na sessão realizada; mudar o preço depois não altera o histórico.'
                : 'Só desta sessão. Vazio usa o valor do paciente ou o padrão.'}
            </p>
          </div>
        )}

        {a.modality === 'ONLINE' && a.status !== 'CANCELLED' && (
          <div className="flex flex-col gap-1.5">
            <label htmlFor="meet-url" className="text-sm font-medium text-stone-800">
              Link da sessão (Meet)
            </label>
            <div className="flex gap-2">
              <UrlInput
                id="meet-url"
                value={meetUrl}
                onValueChange={setMeetUrl}
                aria-invalid={meetError ? true : undefined}
                aria-describedby={meetError ? 'meet-url-error' : undefined}
                placeholder="https://meet.google.com/…"
                className="min-w-0 flex-1"
              />
              <Button
                variant="secondary"
                size="sm"
                loading={busy}
                disabled={meetUrl === (a.meetUrl ?? '') || !!meetError}
                onClick={() =>
                  void run(
                    () => panelApi.appointments.update(a.id, { meetUrl: meetUrl.trim() || null }),
                    'Link salvo.',
                  )
                }
              >
                Salvar
              </Button>
            </div>
            {meetError && (
              <p id="meet-url-error" className="text-xs font-medium text-red-700">
                {meetError}
              </p>
            )}
            {canGenerate && googleConnected && (
              <div>
                <Button
                  variant="secondary"
                  size="sm"
                  loading={busy}
                  onClick={() =>
                    void run(() => panelApi.appointments.generateMeet(a.id), 'Link do Meet gerado.')
                  }
                >
                  Gerar link do Meet
                </Button>
              </div>
            )}
            {a.meetAuto && a.meetUrl && (
              <p className="text-xs text-stone-500">Criado automaticamente pelo Google Agenda.</p>
            )}
            {a.meetUrl && (
              <a
                href={a.meetUrl}
                target="_blank"
                rel="noreferrer"
                className="text-sm font-medium text-brand-700 underline-offset-2 hover:underline"
              >
                Abrir link ↗
              </a>
            )}
          </div>
        )}

        {pending && (
          <div className="flex flex-col gap-2 rounded-lg border border-amber-200 bg-amber-50 p-3">
            <p className="text-sm text-amber-900">
              Pedido feito pelo link público. O horário está reservado até você decidir.
            </p>
            <div className="flex gap-2">
              <Button
                size="sm"
                disabled={busy}
                onClick={() =>
                  void run(
                    () => panelApi.appointments.approve(a.id, {}),
                    'Pedido aprovado. O paciente foi avisado.',
                  ).then(notifyRequestsChanged)
                }
              >
                Aprovar
              </Button>
              <Button
                size="sm"
                variant="secondary"
                disabled={busy}
                onClick={() =>
                  void run(() => panelApi.appointments.decline(a.id), 'Pedido recusado.').then(
                    notifyRequestsChanged,
                  )
                }
              >
                Recusar
              </Button>
            </div>
          </div>
        )}

        {mode === 'reschedule' ? (
          <ReschedulePicker
            appointment={a}
            timezone={timezone}
            onClose={() => setMode('idle')}
            onDone={(updated) => {
              setMode('idle');
              onChange(updated);
            }}
          />
        ) : (
          <div className="flex flex-wrap gap-2">
            {confirmed && (
              <>
                <Button
                  size="sm"
                  disabled={busy}
                  onClick={() => void setStatus('COMPLETED', 'Sessão realizada.')}
                >
                  Marcar realizada
                </Button>
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={busy}
                  onClick={() => void setStatus('NO_SHOW', 'Falta registrada.')}
                >
                  Faltou
                </Button>
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={busy}
                  onClick={() => setMode('reschedule')}
                >
                  Remarcar
                </Button>
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={busy}
                  onClick={() => {
                    setReason('Feriado');
                    setCancelOpen(true);
                  }}
                >
                  Não acontecerá
                </Button>
              </>
            )}
            {completed && (
              <Button
                size="sm"
                disabled={busy}
                variant={a.paid ? 'secondary' : 'primary'}
                onClick={() =>
                  void run(
                    () => panelApi.appointments.update(a.id, { paid: !a.paid }),
                    a.paid ? 'Pagamento desfeito.' : 'Pagamento registrado.',
                  )
                }
              >
                {a.paid ? 'Desfazer pagamento' : 'Marcar como paga'}
              </Button>
            )}
            {(completed || a.status === 'NO_SHOW') && (
              <Button
                variant="ghost"
                size="sm"
                disabled={busy}
                onClick={() => void setStatus('CONFIRMED', 'Sessão reaberta.')}
              >
                Voltar para confirmada
              </Button>
            )}
          </div>
        )}
        {a.seriesId && confirmed && (
          <p className="text-xs text-stone-500">
            Remarcar ou marcar &ldquo;não acontecerá&rdquo; muda só esta data. As outras sessões do
            atendimento recorrente continuam.
          </p>
        )}
      </CardBody>

      <ConfirmDialog
        open={cancelOpen}
        onClose={() => setCancelOpen(false)}
        title="Esta sessão não acontecerá?"
        description="O horário fica livre. As próximas sessões do atendimento recorrente não mudam."
        confirmLabel="Confirmar"
        onConfirm={async () => {
          await run(
            () => panelApi.appointments.cancel(a.id, reason || undefined),
            'Sessão marcada como não acontecerá.',
          );
          setCancelOpen(false);
        }}
      >
        <CancelReasons onChange={setReason} />
      </ConfirmDialog>
    </Card>
  );
}
