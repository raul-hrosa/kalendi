'use client';

import type { AppointmentView, Availability } from '@rhrosa/contracts';
import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import { cn, focusRing } from '@/components/ui/cn';
import { Field, Input } from '@/components/ui/field';
import { Spinner } from '@/components/ui/spinner';
import { Alert } from '@/components/ui/states';
import { useToast } from '@/components/ui/toast';
import { localDateOf } from '@/lib/format';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';

/** Escolha de outro horário livre para uma única sessão (a série não muda). */
export function ReschedulePicker({
  appointment,
  timezone,
  onDone,
  onClose,
}: {
  appointment: AppointmentView;
  timezone: string;
  onDone: (updated: AppointmentView) => void;
  onClose: () => void;
}) {
  const toast = useToast();
  const today = localDateOf(new Date(), timezone);
  const [date, setDate] = useState(localDateOf(appointment.scheduledAt, timezone) >= today ? localDateOf(appointment.scheduledAt, timezone) : today);
  const [availability, setAvailability] = useState<Availability | null>(null);
  const [loading, setLoading] = useState(true);
  const [chosen, setChosen] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    setChosen(null);
    panelApi.appointments
      .availability(appointment.service.id, date)
      .then((a) => !cancelled && setAvailability(a))
      .catch((e) => !cancelled && setError(errorMessage(e)))
      .finally(() => !cancelled && setLoading(false));
    return () => {
      cancelled = true;
    };
  }, [appointment.service.id, date]);

  async function save() {
    if (!chosen) return;
    setSaving(true);
    setError(null);
    try {
      const updated = await panelApi.appointments.reschedule(appointment.id, { startsAt: chosen });
      toast.success('Sessão remarcada.');
      onDone(updated);
    } catch (e) {
      setError(errorMessage(e));
      if (e instanceof ApiRequestError && e.code === 'SLOT_UNAVAILABLE') setDate((d) => d);
    } finally {
      setSaving(false);
    }
  }

  const slots = (availability?.slots ?? []).filter((s) => s.startsAt !== appointment.scheduledAt);

  return (
    <div className="flex flex-col gap-3 rounded-lg border border-stone-200 bg-stone-50 p-3">
      <Field label="Novo dia">
        {(p) => <Input {...p} type="date" min={today} value={date} onChange={(e) => setDate(e.target.value)} />}
      </Field>
      <div>
        <p className="mb-1.5 text-sm font-medium text-stone-800">Horários livres</p>
        {loading ? (
          <Spinner className="size-5 text-brand-600" />
        ) : slots.length === 0 ? (
          <p className="text-sm text-stone-500">Sem horário livre neste dia. Tente outro.</p>
        ) : (
          <div role="radiogroup" aria-label="Horários livres" className="flex flex-wrap gap-1.5">
            {slots.map((s) => (
              <button
                key={s.startsAt}
                type="button"
                role="radio"
                aria-checked={chosen === s.startsAt}
                onClick={() => setChosen(s.startsAt)}
                className={cn(
                  'rounded-md border px-2.5 py-1 text-sm font-medium tabular-nums',
                  focusRing,
                  chosen === s.startsAt
                    ? 'border-brand-600 bg-brand-600 text-white'
                    : 'border-stone-300 bg-white text-stone-800 hover:bg-stone-100',
                )}
              >
                {s.time}
              </button>
            ))}
          </div>
        )}
      </div>
      {error && <Alert tone="danger">{error}</Alert>}
      <div className="flex justify-end gap-2">
        <Button variant="secondary" size="sm" onClick={onClose} disabled={saving}>
          Voltar
        </Button>
        <Button size="sm" onClick={() => void save()} disabled={!chosen} loading={saving}>
          Remarcar
        </Button>
      </div>
    </div>
  );
}
