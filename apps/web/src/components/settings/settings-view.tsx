'use client';

import {
  businessHoursSchema,
  SETTINGS_LIMITS,
  updateSettingsRequestSchema,
  WEEKDAYS,
  type BusinessHours,
  type PaymentRule,
  type ServiceView,
  updateServiceRequestSchema,
  type SettingsView as Settings,
  type UpdateSettingsRequest,
  type Weekday,
} from '@rhrosa/contracts';
import { useState, type FormEvent, type ReactNode } from 'react';
import { PageContainer, PageHeader } from '@/components/panel/panel-shell';
import { usePanel } from '@/components/panel/panel-context';
import { Button } from '@/components/ui/button';
import { Card, CardBody, CardHeader } from '@/components/ui/card';
import { Field, Input } from '@/components/ui/field';
import { ErrorState, LoadingState } from '@/components/ui/states';
import { useToast } from '@/components/ui/toast';
import { useResource } from '@/hooks/use-resource';
import { formatDateTime } from '@/lib/format';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';
import { parsePrice, priceText } from '@/lib/price';
import { BusinessHoursEditor } from './business-hours-editor';

type Save = (body: UpdateSettingsRequest, success: string) => Promise<boolean>;

function Section({
  title,
  description,
  children,
  onSubmit,
  saving,
  dirty,
  id,
}: {
  title: string;
  description?: string;
  children: ReactNode;
  onSubmit: () => void;
  saving: boolean;
  dirty: boolean;
  id: string;
}) {
  return (
    <Card aria-labelledby={`${id}-titulo`}>
      <form
        noValidate
        onSubmit={(e: FormEvent) => {
          e.preventDefault();
          onSubmit();
        }}
      >
        <CardHeader title={<span id={`${id}-titulo`}>{title}</span>} description={description} />
        <CardBody className="flex flex-col gap-4">{children}</CardBody>
        <footer className="flex items-center justify-end gap-3 border-t border-stone-100 bg-stone-50/60 px-5 py-3">
          {dirty && <span className="text-xs text-stone-500">Alterações não salvas</span>}
          <Button type="submit" loading={saving} disabled={!dirty}>
            Salvar
          </Button>
        </footer>
      </form>
    </Card>
  );
}

function NameSection({ settings, save }: { settings: Settings; save: Save }) {
  const [name, setName] = useState(settings.tenant.name);
  const [error, setError] = useState<string>();
  const [saving, setSaving] = useState(false);
  return (
    <Section
      id="empresa"
      title="Empresa"
      description="O nome aparece no painel e nos avisos enviados aos pacientes."
      dirty={name.trim() !== settings.tenant.name}
      saving={saving}
      onSubmit={async () => {
        const r = updateSettingsRequestSchema.safeParse({ name });
        if (!r.success) return setError('O nome precisa ter de 2 a 80 caracteres');
        setError(undefined);
        setSaving(true);
        await save({ name: name.trim() }, 'Nome atualizado.');
        setSaving(false);
      }}
    >
      <Field label="Nome da empresa" error={error} className="max-w-md">
        {(p) => (
          <Input {...p} value={name} maxLength={80} onChange={(e) => setName(e.target.value)} />
        )}
      </Field>
    </Section>
  );
}

function HoursSection({ settings, save }: { settings: Settings; save: Save }) {
  const [hours, setHours] = useState<BusinessHours>(settings.businessHours);
  const [errors, setErrors] = useState<Partial<Record<Weekday, string>>>({});
  const [saving, setSaving] = useState(false);
  return (
    <Section
      id="horarios"
      title="Horário de funcionamento"
      description="A agenda só oferece horários dentro destes blocos. Para pausas (como o almoço), use dois blocos no mesmo dia."
      dirty={JSON.stringify(hours) !== JSON.stringify(settings.businessHours)}
      saving={saving}
      onSubmit={async () => {
        const r = businessHoursSchema.safeParse(hours);
        if (!r.success) {
          const errs: Partial<Record<Weekday, string>> = {};
          for (const i of r.error.issues) {
            const day = i.path[0] as Weekday;
            errs[day] ??= i.message === 'Invalid input' ? 'Horário inválido' : i.message;
          }
          setErrors(errs);
          return;
        }
        setErrors({});
        setSaving(true);
        // Blocos em ordem.
        const sorted = Object.fromEntries(
          WEEKDAYS.map((d) => [d, [...r.data[d]].sort((a, b) => a.start.localeCompare(b.start))]),
        ) as BusinessHours;
        if (await save({ businessHours: sorted }, 'Horários salvos.')) setHours(sorted);
        setSaving(false);
      }}
    >
      <BusinessHoursEditor value={hours} onChange={setHours} errors={errors} />
    </Section>
  );
}

const PARAMS = [
  {
    key: 'slotIntervalMinutes',
    label: 'Intervalo entre horários',
    unit: 'min',
    hint: 'De quanto em quanto tempo a agenda oferece horários.',
  },
  {
    key: 'minLeadMinutes',
    label: 'Antecedência mínima',
    unit: 'min',
    hint: 'Quanto tempo antes um horário deixa de ser oferecido.',
  },
  {
    key: 'bookingHorizonDays',
    label: 'Horizonte da agenda',
    unit: 'dias',
    hint: 'Até quantos dias à frente dá para agendar.',
  },
] as const;

type ParamKey = (typeof PARAMS)[number]['key'];

/** Hoje o psicólogo tem uma sessão só: o primeiro serviço ativo (o mesmo que a agenda e o financeiro usam). */
const primaryService = (items: ServiceView[]) => items.find((s) => s.active) ?? null;

const SESSION_NAME = 'Sessão';
const SESSION_DURATION = { min: 5, max: 480 };
type SessionKey = 'durationMinutes' | 'price';

/**
 * `session`: `undefined` = ainda carregando; `null` = ainda não existe serviço ativo (o primeiro salvamento cria a
 * "Sessão"). A estrutura continua sendo "serviço"; a tela é que mostra um só por enquanto.
 */
function ScheduleSection({
  settings,
  save,
  session,
  onSessionSaved,
}: {
  settings: Settings;
  save: Save;
  session?: ServiceView | null;
  onSessionSaved?: () => void;
}) {
  const toast = useToast();
  const hasSession = session !== undefined;
  const initialSession = {
    durationMinutes: String(session?.durationMinutes ?? 50),
    price: priceText(session ? session.price : 180),
  };
  const [sessionValues, setSessionValues] = useState(initialSession);
  const [sessionErrors, setSessionErrors] = useState<Partial<Record<SessionKey, string>>>({});
  const params = PARAMS;
  const initial = Object.fromEntries(params.map((p) => [p.key, String(settings[p.key])])) as Record<
    ParamKey,
    string
  >;
  const [values, setValues] = useState(initial);
  const [errors, setErrors] = useState<Partial<Record<ParamKey, string>>>({});
  const [saving, setSaving] = useState(false);
  const paramsDirty = params.some((p) => values[p.key] !== initial[p.key]);
  // Sem serviço ativo ainda, o primeiro salvamento cria a sessão com o que está na tela.
  const sessionDirty =
    hasSession &&
    (session === null ||
      sessionValues.durationMinutes !== initialSession.durationMinutes ||
      sessionValues.price !== initialSession.price);
  return (
    <Section
      id="agenda"
      title="Parâmetros da agenda"
      description={
        hasSession ? 'Tempo e valor da sessão, e como a agenda oferece horários.' : undefined
      }
      dirty={paramsDirty || sessionDirty}
      saving={saving}
      onSubmit={async () => {
        const body = Object.fromEntries(params.map((p) => [p.key, Number(values[p.key])]));
        if (hasSession && sessionDirty) {
          const price = parsePrice(sessionValues.price);
          const fields = { durationMinutes: Number(sessionValues.durationMinutes), price };
          const errs: Partial<Record<SessionKey, string>> = {};
          if (Number.isNaN(price)) errs.price = 'Use um valor como 150 ou 150,00';
          if (
            !updateServiceRequestSchema.safeParse({ durationMinutes: fields.durationMinutes })
              .success
          )
            errs.durationMinutes = `Use um número inteiro entre ${SESSION_DURATION.min} e ${SESSION_DURATION.max}`;
          setSessionErrors(errs);
          if (Object.keys(errs).length) return;
          setSaving(true);
          try {
            if (session) await panelApi.services.update(session.id, fields);
            else await panelApi.services.create({ name: SESSION_NAME, ...fields, active: true });
            onSessionSaved?.();
            if (!paramsDirty) toast.success('Dados da sessão salvos.');
          } catch (e) {
            toast.error(errorMessage(e));
            setSaving(false);
            return;
          }
          setSaving(false);
          if (!paramsDirty) return;
        }
        const r = updateSettingsRequestSchema.safeParse(body);
        if (!r.success) {
          const errs: Partial<Record<ParamKey, string>> = {};
          for (const i of r.error.issues) {
            const k = i.path[0] as ParamKey;
            const lim = SETTINGS_LIMITS[k];
            if (lim) errs[k] ??= `Use um número inteiro entre ${lim.min} e ${lim.max}`;
          }
          setErrors(errs);
          return;
        }
        setErrors({});
        setSaving(true);
        await save(r.data, 'Parâmetros da agenda salvos.');
        setSaving(false);
      }}
    >
      <div className="grid gap-4 sm:grid-cols-2">
        {hasSession && (
          <>
            <Field
              label="Tempo da sessão (min)"
              error={sessionErrors.durationMinutes}
              hint={`Quanto dura cada sessão. Entre ${SESSION_DURATION.min} e ${SESSION_DURATION.max}.`}
            >
              {(f) => (
                <Input
                  {...f}
                  type="number"
                  inputMode="numeric"
                  min={SESSION_DURATION.min}
                  max={SESSION_DURATION.max}
                  value={sessionValues.durationMinutes}
                  onChange={(e) =>
                    setSessionValues((v) => ({ ...v, durationMinutes: e.target.value }))
                  }
                />
              )}
            </Field>
            <Field
              label="Valor da sessão (R$)"
              error={sessionErrors.price}
              hint="Base do financeiro e do que o paciente vê. Ex.: 180,00."
            >
              {(f) => (
                <Input
                  {...f}
                  inputMode="decimal"
                  value={sessionValues.price}
                  onChange={(e) => setSessionValues((v) => ({ ...v, price: e.target.value }))}
                />
              )}
            </Field>
          </>
        )}
        {params.map((p) => (
          <Field
            key={p.key}
            label={`${p.label} (${p.unit})`}
            error={errors[p.key]}
            hint={`${p.hint} Entre ${SETTINGS_LIMITS[p.key].min} e ${SETTINGS_LIMITS[p.key].max}.`}
          >
            {(f) => (
              <Input
                {...f}
                type="number"
                inputMode="numeric"
                min={SETTINGS_LIMITS[p.key].min}
                max={SETTINGS_LIMITS[p.key].max}
                value={values[p.key]}
                onChange={(e) => setValues((v) => ({ ...v, [p.key]: e.target.value }))}
              />
            )}
          </Field>
        ))}
      </div>
    </Section>
  );
}

const RULE_OPTIONS = [
  {
    value: 'PAY_LATER',
    label: 'Paga depois',
    hint: 'A sessão realizada fica a receber até você dar a baixa.',
  },
  {
    value: 'PAY_AT_SESSION',
    label: 'Paga na sessão',
    hint: 'Ao marcar a sessão como realizada, ela já conta como paga.',
  },
] as const;

function PublicLinkSection({ settings, save }: { settings: Settings; save: Save }) {
  const toast = useToast();
  const [enabled, setEnabled] = useState(settings.publicBookingEnabled);
  const [saving, setSaving] = useState(false);
  const url = `${typeof window === 'undefined' ? '' : window.location.origin}/agenda/${settings.tenant.slug}`;
  return (
    <Section
      id="link-publico"
      title="Link público de agendamento"
      description="Seus pacientes escolhem um horário livre e você aprova cada pedido. Eles não veem dados de ninguém."
      dirty={enabled !== settings.publicBookingEnabled}
      saving={saving}
      onSubmit={async () => {
        setSaving(true);
        await save(
          { publicBookingEnabled: enabled },
          enabled ? 'Link público ligado.' : 'Link público desligado.',
        );
        setSaving(false);
      }}
    >
      <label className="flex items-center gap-3 text-sm font-medium text-stone-900">
        <input
          type="checkbox"
          checked={enabled}
          onChange={(e) => setEnabled(e.target.checked)}
          className="size-4"
        />
        Receber pedidos pelo link público
      </label>
      <div className="flex items-center gap-2">
        <input
          readOnly
          value={url}
          aria-label="Endereço do link público"
          onFocus={(e) => e.currentTarget.select()}
          className="min-w-0 flex-1 rounded-lg border border-stone-300 bg-stone-50 px-3 py-2 text-sm text-stone-700"
        />
        <Button
          type="button"
          variant="secondary"
          size="sm"
          onClick={() => {
            void navigator.clipboard
              .writeText(url)
              .then(() => toast.success('Link copiado.'))
              .catch(() => toast.error('Não consegui copiar. Selecione o endereço e copie.'));
          }}
        >
          Copiar
        </Button>
      </div>
      {!settings.publicBookingEnabled && (
        <p className="text-sm text-stone-600">
          Enquanto estiver desligado, o link mostra “agenda indisponível”.
        </p>
      )}
    </Section>
  );
}

function PaymentSection({ settings, save }: { settings: Settings; save: Save }) {
  const [rule, setRule] = useState<PaymentRule>(settings.defaultPaymentRule);
  const [saving, setSaving] = useState(false);
  return (
    <Section
      id="pagamento"
      title="Pagamento das sessões"
      description="Regra padrão dos seus pacientes. Em cada paciente você pode escolher outra."
      dirty={rule !== settings.defaultPaymentRule}
      saving={saving}
      onSubmit={async () => {
        setSaving(true);
        await save({ defaultPaymentRule: rule }, 'Regra de pagamento salva.');
        setSaving(false);
      }}
    >
      <div role="radiogroup" aria-label="Regra de pagamento padrão" className="flex flex-col gap-2">
        {RULE_OPTIONS.map((o) => (
          <label
            key={o.value}
            className="flex cursor-pointer items-start gap-3 rounded-lg border border-stone-200 p-3 has-[:checked]:border-brand-600 has-[:checked]:bg-brand-50"
          >
            <input
              type="radio"
              name="payment-rule"
              checked={rule === o.value}
              onChange={() => setRule(o.value)}
              className="mt-1"
            />
            <span>
              <span className="block text-sm font-medium text-stone-900">{o.label}</span>
              <span className="block text-sm text-stone-600">{o.hint}</span>
            </span>
          </label>
        ))}
      </div>
    </Section>
  );
}

/** Configurações (spec 7.7 e 8.1), validadas com os schemas de @rhrosa/contracts. */
export function SettingsView() {
  const { timezone, refreshSession } = usePanel();
  const toast = useToast();
  const res = useResource(() => panelApi.settings.get(), []);
  // A sessão da psicóloga é o primeiro serviço ativo.
  const services = useResource(() => panelApi.services.list(), []);
  const [version, setVersion] = useState(0);

  const save: Save = async (body, success) => {
    try {
      const updated = await panelApi.settings.update(body);
      res.setData(() => updated);
      toast.success(success);
      if (body.name) {
        setVersion((n) => n + 1);
        refreshSession();
      }
      return true;
    } catch (e) {
      const details = e instanceof ApiRequestError ? Object.values(e.fieldErrors())[0] : undefined;
      toast.error(details ? `${errorMessage(e)}: ${details}` : errorMessage(e));
      return false;
    }
  };

  if (res.status === 'loading' || services.status === 'loading') return <LoadingState />;
  if (!res.data) return <ErrorState message={res.error ?? ''} onRetry={res.retry} />;
  const s = res.data;

  return (
    <PageContainer>
      <PageHeader
        title="Configurações"
        description={`Última alteração em ${formatDateTime(s.updatedAt, timezone)} · fuso ${s.tenant.timezone}`}
      />
      {/* Duas colunas em telas largas: ajustes rápidos à esquerda, horários à direita. */}
      <div className="grid items-start gap-6 xl:grid-cols-2">
        <div className="flex flex-col gap-6">
          <NameSection key={`n${version}`} settings={s} save={save} />
          <PublicLinkSection settings={s} save={save} />
          <PaymentSection settings={s} save={save} />
        </div>
        <HoursSection settings={s} save={save} />
      </div>
      <ScheduleSection
        key={`a${services.data ? (primaryService(services.data.items)?.updatedAt ?? 'novo') : ''}`}
        settings={s}
        save={save}
        session={services.data ? primaryService(services.data.items) : undefined}
        onSessionSaved={() => void services.reload()}
      />
    </PageContainer>
  );
}
