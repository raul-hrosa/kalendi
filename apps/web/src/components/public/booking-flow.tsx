'use client';

import {
  normalizeBrPhone,
  type Availability,
  type AvailableDates,
  type PublicProfile,
} from '@rhrosa/contracts';
import Link from 'next/link';
import { useEffect, useState, type FormEvent } from 'react';
import { AccessLinkForm } from '@/components/public/access-link-form';
import { PublicShell } from '@/components/public/public-shell';
import { Button } from '@/components/ui/button';
import { cn, focusRing } from '@/components/ui/cn';
import { Field, Select } from '@/components/ui/field';
import { EmailInput, NameInput, PhoneInput } from '@/components/ui/inputs';
import { Spinner } from '@/components/ui/spinner';
import { Alert } from '@/components/ui/states';
import { formatLocalDate } from '@/lib/format';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { publicApi } from '@/lib/public-api';
import { check, useTouched } from '@/lib/validate';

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
  const { touched, touch, touchAll } = useTouched();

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
        if (alive)
          setPhase(e instanceof ApiRequestError && e.status === 404 ? 'unavailable' : 'error');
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
    touchAll(['name', 'phone', 'email']);
    const next: Record<string, string> = {};
    const nameError = check.name(name, 'Informe o seu nome');
    if (nameError) next['name'] = nameError;
    const e164 = normalizeBrPhone(phone);
    const phoneError = check.phone(phone);
    if (phoneError) next['phone'] = phoneError;
    const emailError = check.email(email);
    if (emailError) next['email'] = emailError;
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
  const service = profile.services.find((x) => x.id === serviceId);
  const live: Record<string, string | undefined> = {
    name: check.name(name, 'Informe o seu nome'),
    phone: check.phone(phone),
    email: check.email(email),
  };
  const shown = (k: string) => (touched[k] ? live[k] : undefined) ?? errors[k];
  const chosenDay = date ? formatLocalDate(date, { short: true }) : null;
  const chosenTime = startsAt ? day?.slots.find((x) => x.startsAt === startsAt)?.time : null;
  const card = 'rounded-xl bg-white p-5 shadow-[0_1px_3px_rgb(31_45_40/0.05)] sm:p-7';
  const pill = (on: boolean) =>
    cn(
      'rounded-(--radius-pill) px-5 py-2.5 text-sm font-medium transition-colors',
      focusRing,
      on
        ? 'bg-brand-600 text-white'
        : 'bg-stone-50 text-stone-800 ring-1 ring-stone-300 ring-inset hover:bg-stone-100',
    );

  return (
    <PublicShell
      wide
      name={profile.name}
      title={`Agendar com ${profile.name}`}
      subtitle="Escolha um dia e um horário livre. O pedido fica pendente até ser confirmado por e-mail."
      note="Não pedimos o motivo da consulta. Seus dados servem só para confirmar o horário."
    >
      {notice && (
        <Alert tone="warning" className="mb-4">
          {notice}
        </Alert>
      )}

      <div className="grid items-start gap-5 lg:grid-cols-[minmax(0,1fr)_20rem]">
        <div className="flex flex-col gap-5">
          <section aria-labelledby="dia" className={card}>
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
            <h2 id="dia" className="mb-3 text-lg font-semibold text-stone-900">
              1. Escolha o dia
            </h2>
            {!dates ? (
              <Spinner className="size-5" />
            ) : dates.dates.length === 0 ? (
              <Alert>Não há horários livres nos próximos dias. Tente de novo mais tarde.</Alert>
            ) : (
              <div className="flex flex-wrap gap-2.5">
                {dates.dates.map((d) => {
                  const label = formatLocalDate(d, { short: true });
                  const on = date === d;
                  return (
                    <button
                      key={d}
                      type="button"
                      aria-pressed={on}
                      aria-label={label}
                      onClick={() => void pickDate(d)}
                      className={cn(
                        'flex min-h-[4.5rem] min-w-[4.5rem] flex-col items-center justify-center rounded-3xl px-3 transition-colors',
                        focusRing,
                        on
                          ? 'bg-brand-600 text-white'
                          : 'bg-stone-50 text-stone-900 ring-1 ring-stone-300 ring-inset hover:bg-stone-100',
                      )}
                    >
                      <span className="text-[13px] capitalize">
                        {label.split(',')[0]?.replace('.', '')}
                      </span>
                      <span className="text-2xl leading-tight font-semibold tabular-nums">
                        {d.slice(8)}
                      </span>
                    </button>
                  );
                })}
              </div>
            )}

            {date && (
              <>
                <h2 id="hora" className="mt-7 mb-3 text-lg font-semibold text-stone-900">
                  2. Escolha o horário
                </h2>
                {loadingDay ? (
                  <Spinner className="size-5" />
                ) : !day || day.slots.length === 0 ? (
                  <Alert>Sem horários livres neste dia. Escolha outro.</Alert>
                ) : (
                  <div className="flex flex-wrap gap-2.5">
                    {day.slots.map((s) => (
                      <button
                        key={s.startsAt}
                        type="button"
                        aria-pressed={startsAt === s.startsAt}
                        onClick={() => setStartsAt(s.startsAt)}
                        className={cn(pill(startsAt === s.startsAt), 'min-w-24 tabular-nums')}
                      >
                        {s.time}
                      </button>
                    ))}
                  </div>
                )}
                {errors['startsAt'] && (
                  <p className="mt-2 text-sm font-medium text-red-700">{errors['startsAt']}</p>
                )}
              </>
            )}
          </section>

          {startsAt && (
            <form
              id="pedido"
              onSubmit={(e) => void onSubmit(e)}
              noValidate
              className={cn(card, 'flex flex-col gap-4')}
            >
              <h2 className="text-lg font-semibold text-stone-900">3. Seus dados</h2>
              {formError && <Alert tone="danger">{formError}</Alert>}
              <div className="grid gap-4 sm:grid-cols-2">
                <Field label="Nome" error={shown('name')}>
                  {(p) => (
                    <NameInput
                      {...p}
                      value={name}
                      onValueChange={setName}
                      onBlur={() => touch('name')}
                    />
                  )}
                </Field>
                <Field label="Telefone (WhatsApp)" hint="Com DDD." error={shown('phone')}>
                  {(p) => (
                    <PhoneInput
                      {...p}
                      value={phone}
                      onValueChange={setPhone}
                      onBlur={() => touch('phone')}
                    />
                  )}
                </Field>
              </div>
              <Field
                label="E-mail"
                hint="Enviaremos a resposta ao pedido para este e-mail."
                error={shown('email')}
              >
                {(p) => (
                  <EmailInput
                    {...p}
                    value={email}
                    onValueChange={setEmail}
                    onBlur={() => touch('email')}
                  />
                )}
              </Field>
              <fieldset>
                <legend className="mb-2 text-sm font-medium text-stone-800">Como prefere</legend>
                <div className="flex flex-wrap gap-2.5">
                  <button
                    type="button"
                    aria-pressed={modality === 'IN_PERSON'}
                    onClick={() => setModality('IN_PERSON')}
                    className={pill(modality === 'IN_PERSON')}
                  >
                    Presencial
                  </button>
                  <button
                    type="button"
                    aria-pressed={modality === 'ONLINE'}
                    onClick={() => setModality('ONLINE')}
                    className={pill(modality === 'ONLINE')}
                  >
                    Online, por vídeo
                  </button>
                </div>
              </fieldset>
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
            </form>
          )}
        </div>

        <aside
          aria-label="Resumo do pedido"
          className={cn(card, 'flex flex-col gap-4 lg:sticky lg:top-6')}
        >
          <h2 className="text-lg font-semibold text-stone-900">Resumo do pedido</h2>
          <p
            className={cn(
              'rounded-2xl px-4 py-3 font-medium',
              startsAt ? 'bg-brand-100 text-brand-900' : 'bg-stone-50 text-stone-600',
            )}
          >
            {startsAt && chosenDay
              ? `${chosenDay}, às ${chosenTime ?? ''}`
              : 'Nenhum horário escolhido ainda.'}
          </p>
          <dl className="flex flex-col gap-1.5 text-sm text-stone-600">
            <div className="flex justify-between gap-3">
              <dt>Formato</dt>
              <dd className="font-medium text-stone-900">
                {modality === 'ONLINE' ? 'Online, por vídeo' : 'Presencial'}
              </dd>
            </div>
            {service && (
              <div className="flex justify-between gap-3">
                <dt>Duração</dt>
                <dd className="font-medium text-stone-900">{service.durationMinutes} minutos</dd>
              </div>
            )}
          </dl>
          <Button
            type="submit"
            form="pedido"
            loading={submitting}
            disabled={!startsAt}
            className="w-full"
          >
            {submitting ? 'Enviando…' : startsAt ? 'Pedir este horário' : 'Escolha um horário'}
          </Button>
          <p className="text-[13px] text-stone-500">
            O horário (fuso {timezone}) fica reservado até a resposta.
          </p>
          <p className="text-[13px] text-stone-500">
            Seus dados são usados só para este atendimento. Veja a{' '}
            <Link href="/privacidade" className="underline underline-offset-2">
              Política de Privacidade
            </Link>
            .
          </p>
        </aside>
      </div>

      <section className={cn(card, 'mt-5')}>
        <h2 className="text-lg font-semibold text-stone-900">Já tem sessões marcadas?</h2>
        <div className="mt-3 max-w-md">
          <AccessLinkForm slug={slug} />
        </div>
      </section>
    </PublicShell>
  );
}
