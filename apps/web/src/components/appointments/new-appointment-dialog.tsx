'use client';

import {
  createAppointmentRequestSchema,
  normalizeBrPhone,
  type AppointmentView,
  type Availability,
  type ContactListItem,
  type ServiceView,
} from '@rhrosa/contracts';
import { useEffect, useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/button';
import { cn, focusRing } from '@/components/ui/cn';
import { Dialog } from '@/components/ui/dialog';
import { Field, Input, Select, Textarea } from '@/components/ui/field';
import { NameInput, PhoneInput } from '@/components/ui/inputs';
import { Spinner } from '@/components/ui/spinner';
import { Alert } from '@/components/ui/states';
import { SegmentedControl } from '@/components/ui/tabs';
import { useToast } from '@/components/ui/toast';
import { contactLabel, formatCurrency, formatLocalDate, formatPhone } from '@/lib/format';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';
import { check } from '@/lib/validate';

type ContactMode = 'existing' | 'new';

function Chip({
  selected,
  onClick,
  children,
  label,
}: {
  selected: boolean;
  onClick: () => void;
  children: React.ReactNode;
  label?: string;
}) {
  return (
    <button
      type="button"
      role="radio"
      aria-checked={selected}
      aria-label={label}
      onClick={onClick}
      className={cn(
        'rounded-lg border px-2.5 py-1.5 text-sm font-medium transition-colors',
        focusRing,
        selected
          ? 'border-brand-700 bg-brand-700 text-white'
          : 'border-stone-300 bg-white text-stone-800 hover:border-brand-400 hover:bg-brand-50',
      )}
    >
      {children}
    </button>
  );
}

/**
 * Criação manual (spec 7.6): serviço → dia com vaga → horário livre → contato
 * existente ou nome e telefone. Conflito de horário (409) recarrega os horários.
 */
export function NewAppointmentDialog({
  open,
  onClose,
  onCreated,
}: {
  open: boolean;
  onClose: () => void;
  onCreated: (a: AppointmentView) => void;
}) {
  const toast = useToast();
  const [services, setServices] = useState<ServiceView[] | null>(null);
  const [serviceId, setServiceId] = useState('');
  const [dates, setDates] = useState<string[] | null>(null);
  const [date, setDate] = useState<string | null>(null);
  const [availability, setAvailability] = useState<Availability | null>(null);
  const [startsAt, setStartsAt] = useState<string | null>(null);
  const [contactMode, setContactMode] = useState<ContactMode>('existing');
  const [search, setSearch] = useState('');
  const [results, setResults] = useState<ContactListItem[] | null>(null);
  const [contactId, setContactId] = useState<string | null>(null);
  const [name, setName] = useState('');
  const [phone, setPhone] = useState('');
  const [notes, setNotes] = useState('');
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [slotsReload, setSlotsReload] = useState(0);

  // Reinicia ao abrir.
  useEffect(() => {
    if (!open) return;
    setServiceId('');
    setDates(null);
    setDate(null);
    setAvailability(null);
    setStartsAt(null);
    setContactMode('existing');
    setSearch('');
    setContactId(null);
    setName('');
    setPhone('+55');
    setNotes('');
    setErrors({});
    setFormError(null);
    panelApi.services
      .list()
      .then((r) => setServices(r.items.filter((s) => s.active)))
      .catch((e: unknown) => setFormError(errorMessage(e)));
  }, [open]);

  useEffect(() => {
    if (!serviceId) return;
    let cancelled = false;
    setDates(null);
    setDate(null);
    setAvailability(null);
    setStartsAt(null);
    panelApi.appointments
      .availableDates(serviceId)
      .then((r) => {
        if (cancelled) return;
        setDates(r.dates);
        setDate(r.dates[0] ?? null);
      })
      .catch((e: unknown) => !cancelled && setFormError(errorMessage(e)));
    return () => {
      cancelled = true;
    };
  }, [serviceId]);

  useEffect(() => {
    if (!serviceId || !date) return;
    let cancelled = false;
    setAvailability(null);
    panelApi.appointments
      .availability(serviceId, date)
      .then((r) => {
        if (cancelled) return;
        setAvailability(r);
        setStartsAt((cur) => (cur && r.slots.some((s) => s.startsAt === cur) ? cur : null));
      })
      .catch((e: unknown) => !cancelled && setFormError(errorMessage(e)));
    return () => {
      cancelled = true;
    };
  }, [serviceId, date, slotsReload]);

  // Busca de contatos com atraso curto.
  useEffect(() => {
    if (!open || contactMode !== 'existing') return;
    let cancelled = false;
    const t = setTimeout(() => {
      panelApi.contacts
        .list({ search: search.trim() || undefined, limit: 8 })
        .then((r) => !cancelled && setResults(r.items))
        .catch(() => !cancelled && setResults([]));
    }, 250);
    return () => {
      cancelled = true;
      clearTimeout(t);
    };
  }, [search, contactMode, open]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setFormError(null);
    const errs: Record<string, string> = {};
    if (!serviceId) errs.service = 'Escolha o serviço';
    if (!startsAt) errs.slot = 'Escolha um horário';
    if (contactMode === 'existing' && !contactId) errs.contact = 'Escolha um contato';
    if (contactMode === 'new') {
      const nameError = check.name(name);
      if (nameError) errs.name = nameError;
      const phoneError = check.phone(phone);
      if (phoneError) errs.phone = phoneError;
    }
    setErrors(errs);
    if (Object.keys(errs).length) return;

    const body = createAppointmentRequestSchema.safeParse({
      serviceId,
      startsAt,
      ...(contactMode === 'existing'
        ? { contactId }
        : { contact: { name: name.trim(), phone: normalizeBrPhone(phone) ?? '' } }),
      ...(notes.trim() ? { notes: notes.trim() } : {}),
    });
    if (!body.success) {
      setFormError(body.error.issues[0]?.message ?? 'Confira os dados');
      return;
    }
    setSubmitting(true);
    try {
      const created = await panelApi.appointments.create(body.data);
      toast.success('Agendamento criado.');
      onCreated(created);
    } catch (err) {
      if (err instanceof ApiRequestError && err.code === 'SLOT_UNAVAILABLE') {
        setFormError(
          'Esse horário acabou de ser ocupado ou não está mais disponível. Escolha outro.',
        );
        setStartsAt(null);
        setSlotsReload((n) => n + 1);
      } else if (err instanceof ApiRequestError && err.code === 'VALIDATION_FAILED') {
        const fe = err.fieldErrors();
        setFormError(Object.values(fe)[0] ?? err.message);
      } else {
        setFormError(errorMessage(err));
      }
    } finally {
      setSubmitting(false);
    }
  }

  const service = services?.find((s) => s.id === serviceId);

  return (
    <Dialog
      open={open}
      onClose={onClose}
      busy={submitting}
      size="lg"
      title="Novo agendamento"
      description="Os horários seguem o expediente e a agenda da empresa."
      footer={
        <>
          <Button variant="secondary" onClick={onClose} disabled={submitting}>
            Cancelar
          </Button>
          <Button type="submit" form="novo-agendamento" loading={submitting}>
            Criar agendamento
          </Button>
        </>
      }
    >
      <form id="novo-agendamento" onSubmit={submit} noValidate className="flex flex-col gap-5">
        {formError && <Alert tone="danger">{formError}</Alert>}

        <Field
          label="1. Serviço"
          error={errors.service}
          hint={
            service
              ? `${service.durationMinutes} min${service.price != null ? ` · ${formatCurrency(service.price)}` : ''}`
              : undefined
          }
        >
          {(p) => (
            <Select
              {...p}
              value={serviceId}
              onChange={(e) => setServiceId(e.target.value)}
              disabled={!services}
            >
              <option value="">{services ? 'Escolha o serviço' : 'Carregando…'}</option>
              {services?.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.name}
                </option>
              ))}
            </Select>
          )}
        </Field>

        {serviceId && (
          <fieldset>
            <legend className="text-sm font-medium text-stone-800">2. Dia</legend>
            {dates === null ? (
              <p className="mt-2 flex items-center gap-2 text-sm text-stone-500">
                <Spinner className="size-4" /> Buscando dias com vaga…
              </p>
            ) : dates.length === 0 ? (
              <p className="mt-2 text-sm text-stone-600">
                Nenhum dia com vaga dentro do horizonte da agenda.
              </p>
            ) : (
              <div
                role="radiogroup"
                aria-label="Dia"
                className="mt-2 flex max-h-32 flex-wrap gap-1.5 overflow-y-auto p-0.5"
              >
                {dates.map((d) => (
                  <Chip
                    key={d}
                    selected={d === date}
                    onClick={() => setDate(d)}
                    label={formatLocalDate(d)}
                  >
                    <span className="inline-block first-letter:uppercase">
                      {formatLocalDate(d, { short: true })}
                    </span>
                  </Chip>
                ))}
              </div>
            )}
          </fieldset>
        )}

        {serviceId && date && (
          <fieldset>
            <legend className="text-sm font-medium text-stone-800">
              3. Horário{' '}
              <span className="font-normal text-stone-500">· {formatLocalDate(date)}</span>
            </legend>
            {availability === null ? (
              <p className="mt-2 flex items-center gap-2 text-sm text-stone-500">
                <Spinner className="size-4" /> Buscando horários…
              </p>
            ) : availability.slots.length === 0 ? (
              <p className="mt-2 text-sm text-stone-600">Sem horários livres neste dia.</p>
            ) : (
              <div
                role="radiogroup"
                aria-label="Horário"
                className="mt-2 flex flex-wrap gap-1.5 p-0.5"
              >
                {availability.slots.map((s) => (
                  <Chip
                    key={s.startsAt}
                    selected={s.startsAt === startsAt}
                    onClick={() => setStartsAt(s.startsAt)}
                  >
                    {s.time}
                  </Chip>
                ))}
              </div>
            )}
            {errors.slot && <p className="mt-1 text-xs font-medium text-red-700">{errors.slot}</p>}
          </fieldset>
        )}

        <fieldset className="flex flex-col gap-3">
          <legend className="mb-2 text-sm font-medium text-stone-800">4. Contato</legend>
          <SegmentedControl
            label="Tipo de contato"
            value={contactMode}
            onChange={setContactMode}
            items={[
              { key: 'existing', label: 'Contato existente' },
              { key: 'new', label: 'Novo contato' },
            ]}
            className="self-start"
          />
          {contactMode === 'existing' ? (
            <div className="flex flex-col gap-2">
              <Field label="Buscar contato" hideLabel>
                {(p) => (
                  <Input
                    {...p}
                    type="search"
                    value={search}
                    onChange={(e) => setSearch(e.target.value)}
                    placeholder="Buscar por nome, telefone ou e-mail"
                  />
                )}
              </Field>
              <div
                role="radiogroup"
                aria-label="Contato"
                className="max-h-44 overflow-y-auto rounded-lg border border-stone-200"
              >
                {results === null ? (
                  <p className="p-3 text-sm text-stone-500">Carregando…</p>
                ) : results.length === 0 ? (
                  <p className="p-3 text-sm text-stone-500">Nenhum contato encontrado.</p>
                ) : (
                  results.map((c) => (
                    <button
                      key={c.id}
                      type="button"
                      role="radio"
                      aria-checked={c.id === contactId}
                      onClick={() => setContactId(c.id)}
                      className={cn(
                        'flex w-full items-center justify-between gap-2 border-b border-stone-100 px-3 py-2 text-left text-sm last:border-0',
                        'focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-brand-600',
                        c.id === contactId ? 'bg-brand-50' : 'hover:bg-stone-50',
                      )}
                    >
                      <span className="min-w-0">
                        <span className="block truncate font-medium text-stone-900">
                          {contactLabel(c)}
                        </span>
                        <span className="block text-xs text-stone-500">{formatPhone(c.phone)}</span>
                      </span>
                      {c.id === contactId && (
                        <span className="text-brand-700" aria-hidden="true">
                          ✓
                        </span>
                      )}
                    </button>
                  ))
                )}
              </div>
              {errors.contact && (
                <p className="text-xs font-medium text-red-700">{errors.contact}</p>
              )}
            </div>
          ) : (
            <div className="grid gap-3 sm:grid-cols-2">
              <Field label="Nome" error={errors.name}>
                {(p) => (
                  <NameInput {...p} value={name} onValueChange={setName} autoComplete="off" />
                )}
              </Field>
              <Field
                label="Telefone (WhatsApp)"
                error={errors.phone}
                hint="DDD e número. Se já existir, usamos o contato."
              >
                {(p) => (
                  <PhoneInput {...p} value={phone} onValueChange={setPhone} />
                )}
              </Field>
            </div>
          )}
        </fieldset>

        <Field label="Observações (opcional)">
          {(p) => (
            <Textarea
              {...p}
              value={notes}
              maxLength={1000}
              onChange={(e) => setNotes(e.target.value)}
            />
          )}
        </Field>
      </form>
    </Dialog>
  );
}
