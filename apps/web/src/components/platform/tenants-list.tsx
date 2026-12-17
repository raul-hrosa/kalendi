'use client';

import type { TenantListQuery } from '@rhrosa/contracts';
import Link from 'next/link';
import { useEffect, useState } from 'react';
import { platformApi } from './api';
import { BUSINESS_LABEL, errorMessage, PLAN_LABEL, StatusBadge, useLoader } from './labels';
import { PageHeader } from './shell';
import {
  cx,
  EmptyState,
  ErrorState,
  fmtNumber,
  fmtRelative,
  Input,
  Loading,
  Select,
  Spinner,
} from './ui';

type StatusFilter = NonNullable<TenantListQuery['status']> | '';

/** Lista de empresas com busca e filtro de status (spec 16.3, Empresas). */
export function TenantsListPage() {
  const [search, setSearch] = useState('');
  const [debounced, setDebounced] = useState('');
  const [status, setStatus] = useState<StatusFilter>('');

  useEffect(() => {
    const t = setTimeout(() => setDebounced(search.trim()), 300);
    return () => clearTimeout(t);
  }, [search]);

  const { data, error, loading, reload } = useLoader(
    () => platformApi.tenants({ search: debounced || undefined, status: status || undefined }),
    [debounced, status],
  );

  return (
    <>
      <PageHeader
        title="Empresas"
        description="Arquivadas ficam ocultas; use o filtro para vê-las."
        actions={
          <Link
            href="/platform/empresas/nova"
            className="inline-flex items-center rounded-md bg-indigo-600 px-4 py-2 text-sm font-medium text-white hover:bg-indigo-700"
          >
            Nova empresa
          </Link>
        }
      />
      <div className="mb-4 flex flex-col gap-3 sm:flex-row sm:items-center">
        <div className="sm:w-80">
          <Input
            type="search"
            aria-label="Buscar por nome ou endereço"
            placeholder="Buscar por nome ou endereço…"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
        </div>
        <div className="sm:w-48">
          <Select
            aria-label="Filtrar por status"
            value={status}
            onChange={(e) => setStatus(e.target.value as StatusFilter)}
          >
            <option value="">Ativas e suspensas</option>
            <option value="ACTIVE">Ativas</option>
            <option value="SUSPENDED">Suspensas</option>
            <option value="ARCHIVED">Arquivadas</option>
            <option value="ALL">Todas</option>
          </Select>
        </div>
        {loading && data && <Spinner className="size-4 text-slate-400" />}
      </div>

      {error && !data ? (
        <ErrorState message={errorMessage(error)} onRetry={reload} />
      ) : !data ? (
        <Loading />
      ) : data.items.length === 0 ? (
        <EmptyState title="Nenhuma empresa encontrada">
          {debounced || status ? 'Tente outra busca ou filtro.' : 'Crie a primeira empresa.'}
        </EmptyState>
      ) : (
        <>
          {/* Celular: cartões. */}
          <ul className="flex flex-col gap-3 md:hidden">
            {data.items.map((t) => (
              <li
                key={t.id}
                className={cx(
                  'rounded-lg border bg-white p-4 shadow-sm',
                  t.status === 'SUSPENDED' ? 'border-amber-300' : 'border-slate-200',
                )}
              >
                <div className="flex items-start justify-between gap-2">
                  <Link
                    href={`/platform/empresas/${t.id}`}
                    className="font-medium text-indigo-700 hover:underline"
                  >
                    {t.name}
                  </Link>
                  <StatusBadge status={t.status} />
                </div>
                <p className="mt-0.5 text-xs text-slate-500">
                  {t.slug} · {BUSINESS_LABEL[t.businessType]}
                </p>
                <dl className="mt-3 grid grid-cols-2 gap-2 text-sm">
                  <div>
                    <dt className="text-xs text-slate-500">Sessões</dt>
                    <dd className="tabular-nums">{fmtNumber(t.appointments30d)}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-slate-500">Último uso</dt>
                    <dd>{fmtRelative(t.lastActivityAt)}</dd>
                  </div>
                </dl>
              </li>
            ))}
          </ul>

          {/* Telas maiores: tabela. */}
          <div className="hidden overflow-x-auto rounded-lg border border-slate-200 bg-white shadow-sm md:block">
            <table className="w-full text-sm">
              <caption className="sr-only">Empresas e uso nos últimos 30 dias</caption>
              <thead className="bg-slate-50 text-left text-slate-500">
                <tr>
                  <th scope="col" className="px-4 py-2 font-medium">
                    Empresa
                  </th>
                  <th scope="col" className="px-4 py-2 font-medium">
                    Ramo
                  </th>
                  <th scope="col" className="px-4 py-2 font-medium">
                    Status
                  </th>
                  <th scope="col" className="px-4 py-2 text-right font-medium">
                    Sessões 30d
                  </th>
                  <th scope="col" className="px-4 py-2 font-medium">
                    Último uso
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {data.items.map((t) => (
                  <tr key={t.id} className={t.status === 'SUSPENDED' ? 'bg-amber-50/60' : ''}>
                    <td className="px-4 py-3">
                      <Link
                        href={`/platform/empresas/${t.id}`}
                        className="font-medium text-indigo-700 hover:underline"
                      >
                        {t.name}
                      </Link>
                      <p className="text-xs text-slate-500">
                        {t.slug}
                        {t.plan ? ` · ${PLAN_LABEL[t.plan]}` : ''}
                      </p>
                    </td>
                    <td className="px-4 py-3">{BUSINESS_LABEL[t.businessType]}</td>
                    <td className="px-4 py-3">
                      <div className="flex flex-wrap gap-1">
                        <StatusBadge status={t.status} />
                      </div>
                    </td>
                    <td className="px-4 py-3 text-right tabular-nums">
                      {fmtNumber(t.appointments30d)}
                    </td>
                    <td className="px-4 py-3 text-slate-600">{fmtRelative(t.lastActivityAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </>
  );
}
