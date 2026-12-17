'use client';

import { PARTNER_STATUSES, type PartnerApplication, type PartnerStatus } from '@rhrosa/contracts';
import Link from 'next/link';
import { useState } from 'react';
import { platformApi } from './api';
import { errorMessage, useLoader } from './labels';
import { PageHeader } from './shell';
import {
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorState,
  fmtRelative,
  Loading,
  Notice,
  Select,
} from './ui';

const STATUS_LABEL: Record<PartnerStatus, string> = {
  NEW: 'Novo',
  CONTACTED: 'Contatado',
  APPROVED: 'Aprovado',
  REJECTED: 'Recusado',
};
const STATUS_TONE: Record<PartnerStatus, 'indigo' | 'amber' | 'green' | 'slate'> = {
  NEW: 'indigo',
  CONTACTED: 'amber',
  APPROVED: 'green',
  REJECTED: 'slate',
};
const EXPERIENCE_LABEL: Record<string, string> = {
  'ate-2': 'Até 2 anos',
  '2-a-5': 'De 2 a 5 anos',
  'mais-de-5': 'Mais de 5 anos',
};
const FORMAT_LABEL: Record<string, string> = {
  online: 'Online',
  presencial: 'Presencial',
  'online-e-presencial': 'Online e presencial',
};

/** (11) 99999-0001, a partir dos dígitos que a landing envia. */
function formatPhone(digits: string) {
  if (digits.length === 11)
    return `(${digits.slice(0, 2)}) ${digits.slice(2, 7)}-${digits.slice(7)}`;
  if (digits.length === 10)
    return `(${digits.slice(0, 2)}) ${digits.slice(2, 6)}-${digits.slice(6)}`;
  return digits;
}

type Filter = PartnerStatus | 'ALL';

/** Pedidos de parceria vindos da landing page: ver, entrar em contato e marcar a situação. */
export function PartnersPage() {
  const [filter, setFilter] = useState<Filter>('NEW');
  const { data, error, loading, reload } = useLoader(
    () => platformApi.partners(filter === 'ALL' ? undefined : filter),
    [filter],
  );

  const total = data ? PARTNER_STATUSES.reduce((sum, s) => sum + (data.counts[s] ?? 0), 0) : 0;

  return (
    <>
      <PageHeader
        title="Parceiros"
        description="Pedidos do formulário “Seja parceiro” da landing page. Você recebe um e-mail a cada novo pedido."
        actions={
          <Button variant="secondary" onClick={reload} loading={loading && Boolean(data)}>
            Atualizar
          </Button>
        }
      />
      <div role="tablist" aria-label="Situação" className="mb-4 flex flex-wrap gap-2">
        {(['NEW', 'CONTACTED', 'APPROVED', 'REJECTED', 'ALL'] as const).map((value) => {
          const active = filter === value;
          const count = value === 'ALL' ? total : (data?.counts[value] ?? 0);
          return (
            <button
              key={value}
              type="button"
              role="tab"
              aria-selected={active}
              onClick={() => setFilter(value)}
              className={`rounded-full px-3.5 py-1.5 text-sm font-medium ring-1 ring-inset transition-colors ${
                active
                  ? 'bg-brand-700 text-white ring-brand-700'
                  : 'bg-white text-slate-700 ring-slate-300 hover:bg-slate-50'
              }`}
            >
              {value === 'ALL' ? 'Todos' : STATUS_LABEL[value]}
              {data && <span className="ml-1.5 opacity-80">{count}</span>}
            </button>
          );
        })}
      </div>
      {error && !data ? (
        <ErrorState message={errorMessage(error)} onRetry={reload} />
      ) : !data ? (
        <Loading />
      ) : data.items.length === 0 ? (
        <EmptyState title="Nenhum pedido aqui">
          {filter === 'NEW'
            ? 'Quando alguém preencher o formulário da landing page, o pedido aparece aqui.'
            : 'Nenhum pedido com essa situação.'}
        </EmptyState>
      ) : (
        <div className="flex flex-col gap-3">
          {data.items.map((item) => (
            <PartnerCard key={item.id} item={item} onChanged={reload} />
          ))}
        </div>
      )}
    </>
  );
}

function PartnerCard({ item, onChanged }: { item: PartnerApplication; onChanged: () => void }) {
  const [saving, setSaving] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);

  async function change(status: PartnerStatus) {
    setSaving(true);
    setFailure(null);
    try {
      await platformApi.setPartnerStatus(item.id, status);
      onChanged();
    } catch (e) {
      setFailure(errorMessage(e));
    } finally {
      setSaving(false);
    }
  }

  const createHref = `/platform/empresas/nova?${new URLSearchParams({ nome: item.name, email: item.email })}`;
  const whatsapp = `https://wa.me/55${item.phone}`;

  return (
    <Card
      title={
        <span className="flex flex-wrap items-center gap-2">
          {item.name}
          <Badge tone={STATUS_TONE[item.status]}>{STATUS_LABEL[item.status]}</Badge>
        </span>
      }
      description={`Recebido ${fmtRelative(item.createdAt)}`}
      actions={
        <>
          <Select
            aria-label={`Situação de ${item.name}`}
            value={item.status}
            disabled={saving}
            onChange={(e) => void change(e.target.value as PartnerStatus)}
          >
            {PARTNER_STATUSES.map((s) => (
              <option key={s} value={s}>
                {STATUS_LABEL[s]}
              </option>
            ))}
          </Select>
          {item.status !== 'REJECTED' && (
            <Link
              href={createHref}
              className="inline-flex items-center rounded-md bg-brand-600 px-3 py-2 text-sm font-medium text-white hover:bg-brand-700"
            >
              Criar empresa
            </Link>
          )}
        </>
      }
    >
      <dl className="grid gap-x-6 gap-y-3 text-sm sm:grid-cols-2">
        <Item label="E-mail">
          <a
            className="text-brand-700 underline-offset-2 hover:underline"
            href={`mailto:${item.email}`}
          >
            {item.email}
          </a>
        </Item>
        <Item label="WhatsApp">
          <a
            className="text-brand-700 underline-offset-2 hover:underline"
            href={whatsapp}
            target="_blank"
            rel="noopener noreferrer"
          >
            {formatPhone(item.phone)}
          </a>
        </Item>
        <Item label="CRP">{item.crp}</Item>
        <Item label="Tempo de atuação">{EXPERIENCE_LABEL[item.experience] ?? item.experience}</Item>
        <Item label="Como atende">{FORMAT_LABEL[item.format] ?? item.format}</Item>
        <Item label="Origem">{item.source}</Item>
        <div className="sm:col-span-2">
          <dt className="text-slate-500">Principal dificuldade</dt>
          <dd className="mt-0.5 whitespace-pre-wrap text-slate-900">
            {item.challenge ?? <span className="text-slate-400">Não informada</span>}
          </dd>
        </div>
      </dl>
      {failure && (
        <div className="mt-3">
          <Notice tone="error">{failure}</Notice>
        </div>
      )}
    </Card>
  );
}

function Item({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div>
      <dt className="text-slate-500">{label}</dt>
      <dd className="mt-0.5 text-slate-900">{children}</dd>
    </div>
  );
}
