'use client';

import { normalizeBrPhone, type Availability, type AvailableDates, type PublicProfile } from '@rhrosa/contracts';
import { useEffect, useState, type FormEvent } from 'react';
import { AccessLinkForm } from '@/components/public/access-link-form';
import { PublicShell } from '@/components/public/public-shell';
import { Button } from '@/components/ui/button';
import { cn, focusRing } from '@/components/ui/cn';
import { Field, Input, Select } from '@/components/ui/field';
import { Spinner } from '@/components/ui/spinner';
import { Alert } from '@/components/ui/states';
import { formatLocalDate } from '@/lib/format';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { publicApi } from '@/lib/public-api';

type Phase = 'loading' | 'unavailable' | 'error' | 'ready' | 'done';

/**
 * Fluxo do paciente no link público: dia, horário, dados e confirmação do pedido.
 * Só mostra horários livres; não há campo de motivo.
 */
export function BookingFlow({ slug }: { slug: string }) {
  const [phase, setPhase] = useState<Phase>('loading');
  const [profile, setProfile] = useState<PublicProfile | null>(null);
  const [serviceId, setServiceId] = useState('');
  const [dates, setDates] = useState<AvailableDates | null>(null);
  const [date, setDate] = useState<string | null>(null);
  const [day, setDay] = useState<Availability | null>(null);
  const [startsAt, setStartsAt] = useState<string | null>(null);
  const [loadingDay, setLoadingDay] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);

  const [name, setName] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [modality, setModality] = useState<'IN_PERSON' | 'ONLINE'>('IN_PERSON');
  const [website, setWebsite] = useState('');
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    let alive = true;
    publicApi
      .profile(slug)
      .then((p) => {
        if (!alive) return;
        setProfile(p);
        setServiceId(p.services[0]?.id ?? '');
        setPhase('ready');
      })
      .catch((e: unknown) => {
        if (alive) setPhase(e instanceof ApiRequestError && e.status === 404 ? 'unavailable' : 'error');
      });
    return () => {
      alive = false;
    };
  }, [slug]);

  async function loadDates(id = serviceId) {
    if (!id) return;
    try {
      const result = await publicApi.availableDates(slug, id);
      setDates(result);
    } catch (e) {
      setNotice(errorMessage(e));
    }
  }

  useEffect(() => {
    if (phase === 'ready' && serviceId) void loadDates(serviceId);
  }, [phase, serviceId]);

  async function pickDate(next: string) {
    setDate(next);
    setStartsAt(null);
    setDay(null);
    setLoadingDay(true);
    try {
      setDay(await publicApi.availability(slug, serviceId, next));
    } catch (e) {
      setNotice(errorMessage(e));
    } finally {
      setLoadingDay(false);
    }
  }

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setFormError(null);
    const next: Record<string, string> = {};
    if (name.trim().length < 2) next['name'] = 'Informe o seu nome.';
    const e164 = normalizeBrPhone(phone);
    if (!e164) next['phone'] = 'Informe o telefone com DDD, por exemplo (11) 99999-0001.';
    if (!/^\S+@\S+\.\S+$/.test(email.trim())) next['email'] = 'Informe um e-mail válido.';
    if (!startsAt) next['startsAt'] = 'Escolha um horário.';
    setErrors(next);
    if (Object.keys(next).length > 0 || !startsAt || !e164) return;

    setSubmitting(true);
    try {
      await publicApi.request(slug, {
        serviceId,
        startsAt,
        modality,
        name: name.trim(),
        phone: e164,
        email: email.trim(),
        ...(website ? { website } : {}),
      });
      setPhase('done');
    } catch (err) {
      setSubmitting(false);
      if (err instanceof ApiRequestError && err.code === 'SLOT_UNAVAILABLE') {
        setStartsAt(null);
        setNotice('Esse horário acabou de ser ocupado. Escolha outro.');
        if (date) void pickDate(date);
        void loadDates();
      } else if (err instanceof ApiRequestError && err.code === 'RATE_LIMITED') {
        setFormError('Muitas tentativas. Aguarde um pouco e tente de novo.');
      } else if (err instanceof ApiRequestError && err.status === 404) {
        setPhase('unavailable');
      } else if (err instanceof ApiRequestError && Object.keys(err.fieldErrors()).length > 0) {
        setErrors(err.fieldErrors());
      } else {
        setFormError(errorMessage(err));
      }
    }
  }

  if (phase === 'loading') {
    return (
      <PublicShell title="Agendar uma sessão">
        <div className="flex justify-center py-16" role="status" aria-label="Carregando">
          <Spinner className="size-6" />
        </div>
      </PublicShell>
    );
  }
  if (phase === 'unavailable') {
    return (
      <PublicShell title="Esta agenda não está disponível">
        <p className="text-sm text-stone-600">
          O endereço pode estar errado ou a agenda não está recebendo pedidos agora.
        </p>
      </PublicShell>
    );
  }
  if (phase === 'error' || !profile) {
    return (
      <PublicShell title="Agendar uma sessão">
        <Alert tone="danger">Não foi possível carregar a agenda. Tente de novo em instantes.</Alert>
      </PublicShell>
    );
  }
  if (phase === 'done') {
    return (
      <PublicShell title="Pedido enviado">
        <Alert tone="success">
          Recebemos o seu pedido. O horário fica reservado e você receberá um e-mail quando ele for
          respondido. Sem resposta em 48 horas, o pedido expira.
        </Alert>
        <section className="mt-8">
          <h2 className="text-base font-semibold text-stone-900">Já tem sessões marcadas?</h2>
          <div className="mt-3">
            <AccessLinkForm slug={slug} />
          </div>
        </section>
      </PublicShell>
    );
  }

  const timezone = profile.timezone;
  return (
    <PublicShell
      title={`Agendar com ${profile.name}`}
      subtitle="Escolha um dia e um horário. O pedido fica pendente até ser confirmado."
    >
      {notice && (
        <Alert tone="warning" className="mb-4">
          {notice}
        </Alert>
      )}

      {profile.services.length > 1 && (
        <Field label="Serviço" className="mb-5">
          {(p) => (
            <Select {...p} value={serviceId} onChange={(e) => setServiceId(e.target.value)}>
              {profile.services.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.name} ({s.durationMinutes} min)
                </option>
              ))}
            </Select>
          )}
        </Field>
      )}

      <section aria-labelledby="dia">
        <h2 id="dia" className="mb-2 text-sm font-semibold text-stone-800">
          1. Escolha o dia
        </h2>
        {!dates ? (
          <Spinner className="size-5" />
        ) : dates.dates.length === 0 ? (
          <Alert>Não há horários livres nos próximos dias. Tente de novo mais tarde.</Alert>
        ) : (
          <div className="flex flex-wrap gap-2">
            {dates.dates.map((d) => (
              <button
                key={d}
                type="button"
                aria-pressed={date === d}
                onClick={() => void pickDate(d)}
                className={cn(
                  'rounded-lg border px-3 py-2 text-sm first-letter:uppercase',
                  focusRing,
                  date === d
                    ? 'border-brand-700 bg-brand-700 text-white'
                    : 'border-stone-300 bg-white text-stone-800 hover:bg-stone-50',
                )}
              >
                {formatLocalDate(d, { short: true })}
              </button>
            ))}
          </div>
        )}
      </section>

      {date && (
        <section aria-labelledby="hora" className="mt-6">
          <h2 id="hora" className="mb-2 text-sm font-semibold text-stone-800">
            2. Escolha o horário
          </h2>
          {loadingDay ? (
            <Spinner className="size-5" />
          ) : !day || day.slots.length === 0 ? (
            <Alert>Sem horários livres neste dia. Escolha outro.</Alert>
          ) : (
            <div className="flex flex-wrap gap-2">
              {day.slots.map((s) => (
                <button
                  key={s.startsAt}
                  type="button"
                  aria-pressed={startsAt === s.startsAt}
                  onClick={() => setStartsAt(s.startsAt)}
                  className={cn(
                    'rounded-lg border px-3 py-2 text-sm tabular-nums',
                    focusRing,
                    startsAt === s.startsAt
                      ? 'border-brand-700 bg-brand-700 text-white'
                      : 'border-stone-300 bg-white text-stone-800 hover:bg-stone-50',
                  )}
                >
                  {s.time}
                </button>
              ))}
            </div>
          )}
          {errors['startsAt'] && <p className="mt-2 text-xs font-medium text-red-700">{errors['startsAt']}</p>}
        </section>
      )}

      {startsAt && (
        <form onSubmit={(e) => void onSubmit(e)} noValidate className="mt-6 flex flex-col gap-4">
          <h2 className="text-sm font-semibold text-stone-800">3. Seus dados</h2>
          {formError && <Alert tone="danger">{formError}</Alert>}
          <Field label="Nome" error={errors['name']}>
            {(p) => <Input {...p} autoComplete="name" value={name} onChange={(e) => setName(e.target.value)} />}
          </Field>
          <Field label="Telefone (WhatsApp)" hint="Com DDD." error={errors['phone']}>
            {(p) => (
              <Input
                {...p}
                type="tel"
                autoComplete="tel"
                inputMode="tel"
                placeholder="(11) 99999-0001"
                value={phone}
                onChange={(e) => setPhone(e.target.value)}
              />
            )}
          </Field>
          <Field label="E-mail" hint="Enviaremos a resposta ao pedido para este e-mail." error={errors['email']}>
            {(p) => (
              <Input
                {...p}
                type="email"
                autoComplete="email"
                inputMode="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
              />
            )}
          </Field>
          <Field label="Modalidade">
            {(p) => (
              <Select {...p} value={modality} onChange={(e) => setModality(e.target.value as typeof modality)}>
                <option value="IN_PERSON">Presencial</option>
                <option value="ONLINE">Online</option>
              </Select>
            )}
          </Field>
          {/* Campo isca: invisível e fora da navegação por teclado. Robôs o preenchem. */}
          <div aria-hidden="true" className="absolute -left-[9999px] h-0 w-0 overflow-hidden">
            <label>
              Site
              <input
                type="text"
                tabIndex={-1}
                autoComplete="off"
                value={website}
                onChange={(e) => setWebsite(e.target.value)}
              />
            </label>
          </div>
          <Button type="submit" loading={submitting} className="w-full">
            {submitting ? 'Enviando…' : 'Pedir este horário'}
          </Button>
          <p className="text-xs text-stone-500">
            O horário (fuso {timezone}) fica reservado até a resposta. Não pedimos o motivo da consulta.
          </p>
        </form>
      )}

      <section className="mt-10 border-t border-stone-200 pt-6">
        <h2 className="text-base font-semibold text-stone-900">Já tem sessões marcadas?</h2>
        <div className="mt-3">
          <AccessLinkForm slug={slug} />
        </div>
      </section>
    </PublicShell>
  );
}
