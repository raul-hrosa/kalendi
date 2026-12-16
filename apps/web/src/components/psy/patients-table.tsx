'use client';

import type { ContactListItem } from '@rhrosa/contracts';
import { useEffect, useState } from 'react';
import { PageContainer, PageHeader } from '@/components/panel/panel-shell';
import { usePanel } from '@/components/panel/panel-context';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { Dialog } from '@/components/ui/dialog';
import { Field, Input } from '@/components/ui/field';
import { IconPlus, IconSearch, IconUsers } from '@/components/ui/icons';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/states';
import { Table, TBody, Td, Th, THead, Tr } from '@/components/ui/table';
import { useToast } from '@/components/ui/toast';
import { useResource } from '@/hooks/use-resource';
import { contactLabel, formatDateTime, formatPhone, initials } from '@/lib/format';
import { errorMessage } from '@/lib/http';
import { API_URL } from '@/lib/api';
import { cn } from '@/components/ui/cn';
import { avatarTone } from './session-row';
import { panelApi } from '@/lib/panel-api';
import { formatCents } from './money';
import { NewPatientDialog } from './new-patient-dialog';
import { SeriesDialog } from './series-dialog';

/** Pacientes do psicólogo: próxima sessão, recorrência ativa e situação de pagamento. */
export function PatientsTable() {
  const { timezone, tenant } = usePanel();
  const toast = useToast();
  const [search, setSearch] = useState('');
  const [query, setQuery] = useState('');
  const [extra, setExtra] = useState<ContactListItem[]>([]);
  const [cursor, setCursor] = useState<string | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const [creating, setCreating] = useState(false);
  const [editing, setEditing] = useState<ContactListItem | null>(null);
  const [exportingId, setExportingId] = useState<string | null>(null);
  const [erasing, setErasing] = useState<ContactListItem | null>(null);
  const [typed, setTyped] = useState('');
  const [erasingBusy, setErasingBusy] = useState(false);
  const [seriesFor, setSeriesFor] = useState<string | null | undefined>(undefined);

  useEffect(() => {
    const t = setTimeout(() => setQuery(search.trim()), 300);
    return () => clearTimeout(t);
  }, [search]);

  const res = useResource(async () => {
    const page = await panelApi.contacts.list({ search: query || undefined, limit: 30 });
    setExtra([]);
    setCursor(page.nextCursor);
    return page;
  }, [query]);

  async function loadMore() {
    if (!cursor) return;
    setLoadingMore(true);
    try {
      const page = await panelApi.contacts.list({ search: query || undefined, cursor, limit: 30 });
      setExtra((e) => [...e, ...page.items]);
      setCursor(page.nextCursor);
    } catch (e) {
      toast.error(errorMessage(e));
    } finally {
      setLoadingMore(false);
    }
  }

  async function exportData(c: ContactListItem) {
    setExportingId(c.id);
    try {
      const r = await fetch(`${API_URL}/contacts/${c.id}/export`, { credentials: 'include' });
      if (!r.ok) throw new Error('Não foi possível exportar os dados.');
      const url = URL.createObjectURL(await r.blob());
      const a = document.createElement('a');
      const safe = contactLabel(c)
        .normalize('NFD')
        .replace(/[^a-zA-Z0-9]+/g, '-')
        .replace(/^-+|-+$/g, '')
        .toLowerCase();
      a.href = url;
      a.download = `paciente-${safe || c.id}.json`;
      a.click();
      URL.revokeObjectURL(url);
    } catch (e) {
      toast.error(errorMessage(e));
    } finally {
      setExportingId(null);
    }
  }

  async function erase(c: ContactListItem) {
    setErasingBusy(true);
    try {
      const r = await panelApi.contacts.erase(c.id);
      toast.success(
        r.cancelledSessions > 0
          ? `Paciente apagado. ${r.cancelledSessions} sessão(ões) futura(s) cancelada(s).`
          : 'Paciente apagado.',
      );
      setErasing(null);
      setTyped('');
      setExtra([]);
      setCursor(null);
      res.reload();
    } catch (e) {
      toast.error(errorMessage(e));
    } finally {
      setErasingBusy(false);
    }
  }

  const items = res.data ? [...res.data.items, ...extra] : [];

  return (
    <PageContainer>
      <PageHeader
        title="Pacientes"
        description="Cadastro, próxima sessão e situação de pagamento."
        actions={
          <Button icon={<IconPlus className="size-4" />} onClick={() => setCreating(true)}>
            Novo paciente
          </Button>
        }
      />
      <Card>
        <div className="border-b border-stone-100 p-4">
          <Field label="Buscar pacientes" hideLabel className="max-w-md">
            {(p) => (
              <div className="relative">
                <IconSearch className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-stone-400" />
                <Input
                  {...p}
                  type="search"
                  value={search}
                  onChange={(e) => setSearch(e.target.value)}
                  placeholder="Buscar por nome, telefone ou e-mail"
                  className="pl-9"
                />
              </div>
            )}
          </Field>
        </div>
        {res.status === 'loading' && <LoadingState />}
        {res.status === 'error' && !res.data && <ErrorState message={res.error} onRetry={res.retry} />}
        {res.data && items.length === 0 && (
          <EmptyState
            icon={<IconUsers />}
            title={query ? 'Nenhum paciente encontrado' : 'Nenhum paciente ainda'}
            description={query ? `Nada encontrado para “${query}”.` : 'Cadastre o primeiro paciente para começar a agendar.'}
            action={
              query ? undefined : (
                <Button icon={<IconPlus className="size-4" />} onClick={() => setCreating(true)}>
                  Novo paciente
                </Button>
              )
            }
          />
        )}
        {items.length > 0 && (
          <Table label="Pacientes">
            <THead>
              <tr>
                <Th>Paciente</Th>
                <Th className="hidden md:table-cell">Recorrência</Th>
                <Th>Próxima sessão</Th>
                <Th className="hidden text-right 2xl:table-cell">Realizadas</Th>
                <Th>Pagamento</Th>
                <Th>
                  <span className="sr-only">Ações</span>
                </Th>
              </tr>
            </THead>
            <TBody>
              {items.map((c) => (
                <Tr key={c.id}>
                  <Td>
                    <div className="flex items-center gap-3">
                      <span
                        aria-hidden
                        className={cn('grid size-9 shrink-0 place-items-center rounded-full text-xs font-semibold', avatarTone(c.name ?? c.phone))}
                      >
                        {initials(c.name ?? c.phone)}
                      </span>
                      <div className="min-w-0">
                        <p className="truncate font-medium text-stone-900">{contactLabel(c)}</p>
                        <p className="truncate text-xs text-stone-500">
                          {formatPhone(c.phone)}
                          {c.email ? ` · ${c.email}` : ''}
                        </p>
                        <p className="mt-0.5 flex gap-3 text-xs">
                          <button
                            type="button"
                            className="text-brand-700 underline-offset-2 hover:underline disabled:opacity-50"
                            disabled={exportingId === c.id}
                            onClick={() => void exportData(c)}
                          >
                            {exportingId === c.id ? 'Exportando…' : 'Exportar dados'}
                          </button>
                          {tenant.role === 'ADMIN' && (
                            <button
                              type="button"
                              className="text-red-700 underline-offset-2 hover:underline"
                              onClick={() => setErasing(c)}
                            >
                              Apagar
                            </button>
                          )}
                        </p>
                      </div>
                    </div>
                  </Td>
                  <Td className="hidden text-stone-600 md:table-cell">{c.seriesLabel ?? '—'}</Td>
                  <Td className="whitespace-nowrap text-stone-700">
                    {c.nextSessionAt ? formatDateTime(c.nextSessionAt, timezone) : '—'}
                  </Td>
                  <Td className="hidden text-right tabular-nums 2xl:table-cell">{c.completedCount}</Td>
                  <Td>
                    {c.receivable.count > 0 ? (
                      <Badge tone="warning">
                        A receber {formatCents(c.receivable.cents)} · {c.receivable.count}
                      </Badge>
                    ) : (
                      <Badge tone="success">Em dia</Badge>
                    )}
                  </Td>
                  <Td className="text-right">
                    <div className="flex justify-end gap-2">
                      <Button variant="secondary" size="sm" onClick={() => setEditing(c)}>
                        Editar
                      </Button>
                      <Button variant="secondary" size="sm" onClick={() => setSeriesFor(c.id)}>
                        Atendimento recorrente
                      </Button>
                    </div>
                  </Td>
                </Tr>
              ))}
            </TBody>
          </Table>
        )}
        {cursor && items.length > 0 && (
          <div className="border-t border-stone-100 p-3 text-center">
            <Button variant="secondary" size="sm" loading={loadingMore} onClick={loadMore}>
              Carregar mais
            </Button>
          </div>
        )}
      </Card>

      <NewPatientDialog
        open={creating}
        onClose={() => setCreating(false)}
        onCreated={() => {
          setCreating(false);
          void res.reload();
        }}
      />
      <NewPatientDialog
        key={editing?.id ?? 'edit-none'}
        open={editing !== null}
        patient={editing ?? undefined}
        onClose={() => setEditing(null)}
        onCreated={() => {
          setEditing(null);
          void res.reload();
        }}
      />
      <Dialog
        open={erasing !== null}
        onClose={() => {
          setErasing(null);
          setTyped('');
        }}
        title="Apagar este paciente?"
        description="É irreversível. O nome, o telefone, o e-mail, as anotações e as conversas somem, e as sessões futuras são canceladas. Os valores e pagamentos já registrados continuam no Financeiro."
        size="sm"
        busy={erasingBusy}
        footer={
          <>
            <Button
              variant="secondary"
              disabled={erasingBusy}
              onClick={() => {
                setErasing(null);
                setTyped('');
              }}
            >
              Voltar
            </Button>
            <Button
              variant="danger"
              loading={erasingBusy}
              disabled={typed !== 'APAGAR'}
              onClick={() => erasing && void erase(erasing)}
            >
              Apagar paciente
            </Button>
          </>
        }
      >
        <Field label="Para confirmar, digite APAGAR">
          {(p) => (
            <Input {...p} value={typed} onChange={(e) => setTyped(e.target.value)} autoComplete="off" />
          )}
        </Field>
      </Dialog>
      <SeriesDialog
        key={seriesFor ?? 'none'}
        open={seriesFor !== undefined}
        defaultContactId={seriesFor ?? undefined}
        onClose={() => setSeriesFor(undefined)}
        onCreated={() => void res.reload()}
      />
    </PageContainer>
  );
}
