'use client';

import { AUDIT_ACTION_LABELS, type AuditEntryView } from '@rhrosa/contracts';
import Link from 'next/link';
import { useEffect, useState } from 'react';
import { platformApi } from './api';
import { errorMessage, useLoader } from './labels';
import { PageHeader } from './shell';
import {
  Badge,
  Button,
  EmptyState,
  ErrorState,
  Field,
  fmtDateTime,
  Input,
  Loading,
  Notice,
  Select,
} from './ui';

const ACTION_GROUPS = [
  { value: '', label: 'Todas as ações' },
  { value: 'tenant.', label: 'Empresas' },
  { value: 'module.', label: 'Módulos' },
  { value: 'user.', label: 'Usuários e convites' },
  { value: 'invite.', label: 'Aceite de convites' },
  { value: 'membership.', label: 'Remoção de acesso' },
  { value: 'support.', label: 'Sessões de suporte' },
  { value: 'demo.', label: 'Dados de demonstração' },
  { value: 'auth.', label: 'Login' },
  { value: 'settings.', label: 'Configurações (painel)' },
];

function summary(metadata: unknown): string {
  if (!metadata || typeof metadata !== 'object') return '';
  const m = metadata as Record<string, unknown>;
  const parts: string[] = [];
  if (typeof m['reason'] === 'string') parts.push(`Motivo: ${m['reason']}`);
  if (typeof m['email'] === 'string') parts.push(m['email']);
  if (m['changes'] && typeof m['changes'] === 'object') {
    parts.push(`Alterou: ${Object.keys(m['changes'] as object).join(', ')}`);
  }
  if (Array.isArray(m['fields'])) parts.push(`Campos: ${(m['fields'] as string[]).join(', ')}`);
  return parts.join(' · ');
}

/** Lista da auditoria com filtros. Com `tenantId`, vira a aba Auditoria da empresa. */
export function AuditList({ tenantId }: { tenantId?: string }) {
  const [filters, setFilters] = useState({
    tenantId: tenantId ?? '',
    actor: '',
    action: '',
    from: '',
    to: '',
  });
  const [applied, setApplied] = useState(filters);
  const [extra, setExtra] = useState<AuditEntryView[]>([]);
  const [cursor, setCursor] = useState<string | null>(null);
  const [moreError, setMoreError] = useState<string | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);

  const tenants = useLoader(
    () => (tenantId ? Promise.resolve(null) : platformApi.tenants({ status: 'ALL' })),
    [tenantId],
  );
  const query = () => ({
    tenantId: applied.tenantId || undefined,
    actor: applied.actor.trim() || undefined,
    action: applied.action || undefined,
    from: applied.from ? new Date(`${applied.from}T00:00:00`).toISOString() : undefined,
    to: applied.to ? new Date(`${applied.to}T23:59:59.999`).toISOString() : undefined,
    limit: 50,
  });
  const { data, error, loading, reload } = useLoader(() => platformApi.audit(query()), [applied]);

  useEffect(() => {
    setExtra([]);
    setCursor(data?.nextCursor ?? null);
  }, [data]);

  async function loadMore() {
    if (!cursor) return;
    setLoadingMore(true);
    setMoreError(null);
    try {
      const page = await platformApi.audit({ ...query(), cursor });
      setExtra((list) => [...list, ...page.items]);
      setCursor(page.nextCursor);
    } catch (e) {
      setMoreError(errorMessage(e));
    } finally {
      setLoadingMore(false);
    }
  }

  const items = [...(data?.items ?? []), ...extra];

  return (
    <div className="flex flex-col gap-4">
      <form
        className="grid gap-3 rounded-lg border border-slate-200 bg-white p-4 sm:grid-cols-2 lg:grid-cols-5"
        onSubmit={(e) => {
          e.preventDefault();
          setApplied({ ...filters });
        }}
      >
        {!tenantId && (
          <Field label="Empresa">
            {(p) => (
              <Select
                {...p}
                value={filters.tenantId}
                onChange={(e) => setFilters((f) => ({ ...f, tenantId: e.target.value }))}
              >
                <option value="">Todas</option>
                {tenants.data?.items.map((t) => (
                  <option key={t.id} value={t.id}>
                    {t.name}
                  </option>
                ))}
              </Select>
            )}
          </Field>
        )}
        <Field label="Autor">
          {(p) => (
            <Input
              {...p}
              placeholder="Nome ou e-mail"
              value={filters.actor}
              onChange={(e) => setFilters((f) => ({ ...f, actor: e.target.value }))}
            />
          )}
        </Field>
        <Field label="Ação">
          {(p) => (
            <Select
              {...p}
              value={filters.action}
              onChange={(e) => setFilters((f) => ({ ...f, action: e.target.value }))}
            >
              {ACTION_GROUPS.map((a) => (
                <option key={a.value} value={a.value}>
                  {a.label}
                </option>
              ))}
            </Select>
          )}
        </Field>
        <Field label="De">
          {(p) => (
            <Input
              {...p}
              type="date"
              value={filters.from}
              onChange={(e) => setFilters((f) => ({ ...f, from: e.target.value }))}
            />
          )}
        </Field>
        <Field label="Até">
          {(p) => (
            <Input
              {...p}
              type="date"
              value={filters.to}
              onChange={(e) => setFilters((f) => ({ ...f, to: e.target.value }))}
            />
          )}
        </Field>
        <div className="flex items-end gap-2 sm:col-span-2 lg:col-span-5">
          <Button type="submit" loading={loading && Boolean(data)}>
            Filtrar
          </Button>
          <Button
            variant="ghost"
            onClick={() => {
              const clean = { tenantId: tenantId ?? '', actor: '', action: '', from: '', to: '' };
              setFilters(clean);
              setApplied(clean);
            }}
          >
            Limpar
          </Button>
        </div>
      </form>

      {error && !data ? (
        <ErrorState message={errorMessage(error)} onRetry={reload} />
      ) : !data ? (
        <Loading />
      ) : items.length === 0 ? (
        <EmptyState title="Nenhum registro encontrado" />
      ) : (
        <ol className="divide-y divide-slate-100 rounded-lg border border-slate-200 bg-white shadow-sm">
          {items.map((entry) => (
            <li key={entry.id} className="flex flex-col gap-1 px-4 py-3 sm:flex-row sm:gap-4">
              <time
                dateTime={entry.createdAt}
                className="shrink-0 text-xs text-slate-500 tabular-nums sm:w-32 sm:pt-0.5"
              >
                {fmtDateTime(entry.createdAt)}
              </time>
              <div className="min-w-0 flex-1">
                <p className="flex flex-wrap items-center gap-2 text-sm">
                  <span className="font-medium text-slate-900">
                    {AUDIT_ACTION_LABELS[entry.action] ?? entry.action}
                  </span>
                  <code className="text-xs text-slate-400">{entry.action}</code>
                  {entry.viaSupportSession && <Badge tone="amber">Sessão de suporte</Badge>}
                </p>
                <p className="text-sm text-slate-600">
                  {entry.actor.name} <span className="text-slate-400">({entry.actor.email})</span>
                  {!tenantId && entry.tenant && (
                    <>
                      {' em '}
                      <Link
                        href={`/platform/empresas/${entry.tenant.id}`}
                        className="text-indigo-700 hover:underline"
                      >
                        {entry.tenant.name}
                      </Link>
                    </>
                  )}
                </p>
                {summary(entry.metadata) && (
                  <p className="mt-0.5 break-words text-xs text-slate-500">
                    {summary(entry.metadata)}
                  </p>
                )}
              </div>
            </li>
          ))}
        </ol>
      )}
      {moreError && <Notice tone="error">{moreError}</Notice>}
      {cursor && (
        <div>
          <Button variant="secondary" onClick={loadMore} loading={loadingMore}>
            Carregar mais
          </Button>
        </div>
      )}
    </div>
  );
}

export function AuditPage() {
  return (
    <>
      <PageHeader
        title="Auditoria"
        description="Ações administrativas registradas, mais recentes primeiro. A trilha não pode ser alterada."
      />
      <AuditList />
    </>
  );
}
