'use client';

import type {
  InviteLink,
  MemberView,
  TenantDetail,
  TenantPlanView,
  UpdatePlanRequest,
} from '@rhrosa/contracts';
import { useState, type FormEvent } from 'react';
import { platformApi, PlatformApiError } from './api';
import { errorMessage, PLAN_LABEL, useLoader } from './labels';
import {
  Badge,
  Button,
  Card,
  CopyField,
  EmptyState,
  ErrorState,
  Field,
  fmtDateTime,
  fmtMoney,
  fmtRelative,
  Input,
  Loading,
  Modal,
  Notice,
  Select,
} from './ui';

// ───────────── Usuários ─────────────

const INVITE_STATUS = {
  PENDING: { label: 'Pendente', tone: 'amber' },
  USED: { label: 'Usado', tone: 'green' },
  EXPIRED: { label: 'Vencido', tone: 'slate' },
} as const;

export function MembersTab({ tenantId }: { tenantId: string }) {
  const { data, error, reload } = useLoader(() => platformApi.members(tenantId), [tenantId]);
  const [email, setEmail] = useState('');
  const [inviting, setInviting] = useState(false);
  const [inviteError, setInviteError] = useState<string | null>(null);
  const [link, setLink] = useState<{ title: string; link: InviteLink } | null>(null);
  const [removing, setRemoving] = useState<MemberView | null>(null);
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);

  async function invite(e: FormEvent) {
    e.preventDefault();
    setInviting(true);
    setInviteError(null);
    try {
      const created = await platformApi.invite(tenantId, { email: email.trim() });
      setLink({ title: `Convite para ${created.email}`, link: created });
      setEmail('');
      await reload();
    } catch (err) {
      setInviteError(
        err instanceof PlatformApiError
          ? (err.fieldError('email') ?? err.message)
          : errorMessage(err),
      );
    } finally {
      setInviting(false);
    }
  }

  async function run(action: () => Promise<unknown>) {
    setBusy(true);
    setActionError(null);
    try {
      await action();
      await reload();
    } catch (e) {
      setActionError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  }

  if (error && !data) return <ErrorState message={errorMessage(error)} onRetry={reload} />;
  if (!data) return <Loading />;
  return (
    <div className="flex flex-col gap-4">
      <Card
        title="Convidar"
        description="Gera um link de 7 dias para copiar e enviar. Não enviamos e-mail."
      >
        <form
          onSubmit={invite}
          className="flex flex-col gap-2 sm:flex-row sm:items-start"
          noValidate
        >
          <div className="flex-1">
            <Field label="E-mail" error={inviteError ?? undefined}>
              {(p) => (
                <Input
                  {...p}
                  type="email"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="pessoa@empresa.com.br"
                />
              )}
            </Field>
          </div>
          <Button type="submit" className="sm:mt-6" loading={inviting} disabled={!email.trim()}>
            Gerar convite
          </Button>
        </form>
      </Card>

      {actionError && <Notice tone="error">{actionError}</Notice>}

      <Card title="Usuários com acesso">
        {data.members.length === 0 ? (
          <EmptyState title="Ninguém com acesso ainda">Gere um convite acima.</EmptyState>
        ) : (
          <ul className="divide-y divide-slate-100">
            {data.members.map((m) => (
              <li key={m.userId} className="flex flex-col gap-2 py-3 sm:flex-row sm:items-center">
                <div className="min-w-0 flex-1">
                  <p className="font-medium text-slate-900">
                    {m.name} {!m.active && <Badge tone="amber">Ainda não definiu senha</Badge>}
                  </p>
                  <p className="truncate text-sm text-slate-600">{m.email}</p>
                  <p className="text-xs text-slate-400">
                    {m.role === 'ADMIN' ? 'Administrador' : 'Atendente'} · último acesso{' '}
                    {fmtRelative(m.lastLoginAt)}
                  </p>
                </div>
                <div className="flex flex-wrap gap-2">
                  <Button
                    variant="secondary"
                    size="sm"
                    disabled={busy}
                    onClick={() =>
                      run(async () => {
                        const created = await platformApi.passwordReset(tenantId, m.userId);
                        setLink({ title: `Redefinição de senha de ${m.name}`, link: created });
                      })
                    }
                  >
                    Link de nova senha
                  </Button>
                  <Button variant="ghost" size="sm" disabled={busy} onClick={() => setRemoving(m)}>
                    Remover
                  </Button>
                </div>
              </li>
            ))}
          </ul>
        )}
      </Card>

      <Card title="Convites e links">
        {data.invites.length === 0 ? (
          <EmptyState title="Nenhum convite gerado" />
        ) : (
          <ul className="divide-y divide-slate-100">
            {data.invites.map((i) => (
              <li key={i.id} className="flex flex-col gap-2 py-3 sm:flex-row sm:items-center">
                <div className="min-w-0 flex-1">
                  <p className="flex flex-wrap items-center gap-2 text-sm font-medium text-slate-900">
                    <span className="truncate">{i.email}</span>
                    <Badge tone={INVITE_STATUS[i.status].tone}>
                      {INVITE_STATUS[i.status].label}
                    </Badge>
                    {i.purpose === 'PASSWORD_RESET' && <Badge tone="indigo">Nova senha</Badge>}
                  </p>
                  <p className="text-xs text-slate-500">
                    Por {i.createdBy.name} em {fmtDateTime(i.createdAt)} ·{' '}
                    {i.status === 'USED'
                      ? `usado em ${fmtDateTime(i.usedAt)}`
                      : `vence em ${fmtDateTime(i.expiresAt)}`}
                  </p>
                </div>
                {i.status === 'PENDING' && (
                  <Button
                    variant="ghost"
                    size="sm"
                    disabled={busy}
                    onClick={() => run(() => platformApi.revokeInvite(tenantId, i.id))}
                  >
                    Revogar
                  </Button>
                )}
              </li>
            ))}
          </ul>
        )}
      </Card>

      <Modal
        open={link !== null}
        title={link?.title ?? ''}
        onClose={() => setLink(null)}
        footer={<Button onClick={() => setLink(null)}>Pronto</Button>}
      >
        {link && (
          <>
            <p>
              Copie o link e envie para a pessoa. Ele vale até {fmtDateTime(link.link.expiresAt)} e
              só pode ser usado uma vez. Por segurança, ele não aparece de novo.
            </p>
            <CopyField label="Link" value={link.link.url} />
          </>
        )}
      </Modal>

      <Modal
        open={removing !== null}
        title="Remover acesso"
        onClose={() => !busy && setRemoving(null)}
        footer={
          <>
            <Button variant="secondary" onClick={() => setRemoving(null)} disabled={busy}>
              Cancelar
            </Button>
            <Button
              variant="danger"
              loading={busy}
              onClick={() =>
                removing &&
                run(async () => {
                  await platformApi.removeMember(tenantId, removing.userId);
                  setRemoving(null);
                })
              }
            >
              Remover
            </Button>
          </>
        }
      >
        <p>
          {removing?.name} ({removing?.email}) perde o acesso a esta empresa na hora. A conta dele
          continua existindo.
        </p>
      </Modal>
    </div>
  );
}

// ───────────── Plano ─────────────

export function PlanTab({ tenant, onChanged }: { tenant: TenantDetail; onChanged: () => void }) {
  const [editing, setEditing] = useState(false);
  const plan = tenant.plan;
  return (
    <div className="flex flex-col gap-4">
      <Card
        title="Plano contratado"
        description="A cobrança é feita fora do sistema; aqui fica o valor combinado com a psicóloga."
        actions={
          <Button variant="secondary" size="sm" onClick={() => setEditing(true)}>
            Alterar plano
          </Button>
        }
      >
        {plan ? (
          <dl className="grid grid-cols-2 gap-3 text-sm md:grid-cols-4">
            <div>
              <dt className="text-slate-500">Plano</dt>
              <dd className="font-medium">{PLAN_LABEL[plan.plan]}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Mensalidade</dt>
              <dd>{fmtMoney(plan.monthlyPriceCents)}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Implementação</dt>
              <dd>{fmtMoney(plan.setupFeeCents)}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Ciclo</dt>
              <dd>{plan.billingCycle === 'MONTHLY' ? 'Mensal' : 'Anual'}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Início</dt>
              <dd>{new Date(`${plan.startedAt}T12:00:00`).toLocaleDateString('pt-BR')}</dd>
            </div>
          </dl>
        ) : (
          <EmptyState title="Sem plano cadastrado" />
        )}
      </Card>
      {editing && (
        <PlanModal
          tenantId={tenant.id}
          plan={plan}
          onClose={() => setEditing(false)}
          onSaved={() => {
            setEditing(false);
            onChanged();
          }}
        />
      )}
    </div>
  );
}

const toReais = (cents: number) => (cents / 100).toFixed(2).replace('.', ',');
const toCents = (value: string) => {
  const n = Number(value.replace(/\./g, '').replace(',', '.'));
  return Number.isFinite(n) && n >= 0 ? Math.round(n * 100) : null;
};

function PlanModal({
  tenantId,
  plan,
  onClose,
  onSaved,
}: {
  tenantId: string;
  plan: TenantPlanView | null;
  onClose: () => void;
  onSaved: () => void;
}) {
  const p = plan;
  const [kind, setKind] = useState(p?.plan ?? 'ESSENTIAL');
  const [monthly, setMonthly] = useState(toReais(p?.monthlyPriceCents ?? 1990));
  const [setup, setSetup] = useState(toReais(p?.setupFeeCents ?? 0));
  const [cycle, setCycle] = useState(p?.billingCycle ?? 'MONTHLY');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function save() {
    const body: UpdatePlanRequest = {
      plan: kind,
      billingCycle: cycle,
      monthlyPriceCents: toCents(monthly) ?? -1,
      setupFeeCents: toCents(setup) ?? -1,
    };
    if ([body.monthlyPriceCents, body.setupFeeCents].some((v) => v! < 0)) {
      setError('Confira os valores: use números positivos, como 19,90.');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await platformApi.updatePlan(tenantId, body);
      onSaved();
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal
      open
      title="Alterar plano"
      onClose={() => !busy && onClose()}
      footer={
        <>
          <Button variant="secondary" onClick={onClose} disabled={busy}>
            Cancelar
          </Button>
          <Button loading={busy} onClick={save}>
            Salvar
          </Button>
        </>
      }
    >
      <div className="grid gap-3 sm:grid-cols-2">
        <Field label="Plano">
          {(f) => (
            <Select
              {...f}
              value={kind}
              onChange={(e) => {
                const next = e.target.value as typeof kind;
                setKind(next);
                if (next === 'ESSENTIAL') {
                  setMonthly('19,90');
                  setSetup('0,00');
                } else if (next === 'PROFESSIONAL') {
                  setMonthly('49,90');
                  setSetup('0,00');
                }
              }}
            >
              {Object.entries(PLAN_LABEL).map(([k, label]) => (
                <option key={k} value={k}>
                  {label}
                </option>
              ))}
            </Select>
          )}
        </Field>
        <Field label="Ciclo">
          {(f) => (
            <Select {...f} value={cycle} onChange={(e) => setCycle(e.target.value as typeof cycle)}>
              <option value="MONTHLY">Mensal</option>
              <option value="ANNUAL">Anual</option>
            </Select>
          )}
        </Field>
        <Field label="Mensalidade (R$)">
          {(f) => (
            <Input
              {...f}
              inputMode="decimal"
              value={monthly}
              onChange={(e) => setMonthly(e.target.value)}
            />
          )}
        </Field>
        <Field label="Implementação (R$)">
          {(f) => (
            <Input
              {...f}
              inputMode="decimal"
              value={setup}
              onChange={(e) => setSetup(e.target.value)}
            />
          )}
        </Field>
      </div>
      {error && <Notice tone="error">{error}</Notice>}
    </Modal>
  );
}
