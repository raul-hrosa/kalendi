'use client';

import { createServiceRequestSchema, WHATSAPP_LIMITS, type ServiceView } from '@rhrosa/contracts';
import { useState, type FormEvent } from 'react';
import { PageContainer, PageHeader } from '@/components/panel/panel-shell';
import { Badge } from '@/components/ui/badge';
import { Button, IconButton } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { Dialog } from '@/components/ui/dialog';
import { Field, Input, Switch, Textarea } from '@/components/ui/field';
import { IconEdit, IconPlus, IconTag } from '@/components/ui/icons';
import { Alert, EmptyState, ErrorState, LoadingState } from '@/components/ui/states';
import { Table, TBody, Td, Th, THead, Tr } from '@/components/ui/table';
import { useToast } from '@/components/ui/toast';
import { useResource } from '@/hooks/use-resource';
import { formatCurrency } from '@/lib/format';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';
import { parsePrice, priceText } from '@/lib/price';

function ServiceDialog({
  service,
  open,
  onClose,
  onSaved,
}: {
  service: ServiceView | null;
  open: boolean;
  onClose: () => void;
  onSaved: (s: ServiceView) => void;
}) {
  const toast = useToast();
  const [name, setName] = useState(service?.name ?? '');
  const [description, setDescription] = useState(service?.description ?? '');
  const [duration, setDuration] = useState(String(service?.durationMinutes ?? 30));
  const [price, setPrice] = useState(priceText(service?.price ?? null));
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setFormError(null);
    const p = parsePrice(price);
    const errs: Record<string, string> = {};
    if (Number.isNaN(p)) errs.price = 'Use um valor como 150 ou 150,00';
    const parsed = createServiceRequestSchema.safeParse({
      name,
      description,
      durationMinutes: Number(duration),
      price: Number.isNaN(p) ? null : p,
    });
    if (!parsed.success) {
      for (const i of parsed.error.issues) {
        const k = String(i.path[0]);
        errs[k] ??= k === 'durationMinutes' ? 'Duração entre 5 e 480 minutos' : i.message;
      }
    }
    setErrors(errs);
    if (Object.keys(errs).length || !parsed.success) return;
    setSaving(true);
    try {
      const { active: _active, ...fields } = parsed.data;
      const saved = service
        ? await panelApi.services.update(service.id, fields)
        : await panelApi.services.create(parsed.data);
      toast.success(service ? 'Serviço atualizado.' : 'Serviço criado.');
      onSaved(saved);
    } catch (err) {
      if (err instanceof ApiRequestError && err.code === 'VALIDATION_FAILED')
        setErrors(err.fieldErrors());
      setFormError(errorMessage(err));
    } finally {
      setSaving(false);
    }
  }

  return (
    <Dialog
      open={open}
      onClose={onClose}
      busy={saving}
      title={service ? 'Editar serviço' : 'Novo serviço'}
      description="Nome e descrição aparecem na lista que o bot envia ao cliente."
      footer={
        <>
          <Button variant="secondary" onClick={onClose} disabled={saving}>
            Cancelar
          </Button>
          <Button type="submit" form="form-servico" loading={saving}>
            Salvar
          </Button>
        </>
      }
    >
      <form id="form-servico" onSubmit={submit} noValidate className="flex flex-col gap-4">
        {formError && <Alert tone="danger">{formError}</Alert>}
        <Field
          label="Nome"
          error={errors.name}
          hint={`${name.length}/${WHATSAPP_LIMITS.listItemTitleMaxLength} caracteres`}
        >
          {(p) => (
            <Input
              {...p}
              value={name}
              maxLength={WHATSAPP_LIMITS.listItemTitleMaxLength}
              onChange={(e) => setName(e.target.value)}
            />
          )}
        </Field>
        <Field
          label="Descrição (opcional)"
          error={errors.description}
          hint={`${description.length}/${WHATSAPP_LIMITS.listItemDescriptionMaxLength} caracteres`}
        >
          {(p) => (
            <Textarea
              {...p}
              value={description}
              maxLength={WHATSAPP_LIMITS.listItemDescriptionMaxLength}
              onChange={(e) => setDescription(e.target.value)}
            />
          )}
        </Field>
        <div className="grid gap-4 sm:grid-cols-2">
          <Field label="Duração (minutos)" error={errors.durationMinutes}>
            {(p) => (
              <Input
                {...p}
                type="number"
                min={5}
                max={480}
                step={5}
                value={duration}
                onChange={(e) => setDuration(e.target.value)}
              />
            )}
          </Field>
          <Field
            label="Preço em R$ (opcional)"
            error={errors.price}
            hint="Deixe vazio para não mostrar preço."
          >
            {(p) => (
              <Input
                {...p}
                inputMode="decimal"
                value={price}
                placeholder="0,00"
                onChange={(e) => setPrice(e.target.value)}
              />
            )}
          </Field>
        </div>
      </form>
    </Dialog>
  );
}

/** Serviços (spec 7.5): CRUD simples; desativar tira o serviço do bot. */
export function ServicesView() {
  const toast = useToast();
  const res = useResource(() => panelApi.services.list(), []);
  const [editing, setEditing] = useState<ServiceView | 'new' | null>(null);
  const [toggling, setToggling] = useState<string | null>(null);

  const upsert = (s: ServiceView) =>
    res.setData((d) => {
      const exists = d.items.some((i) => i.id === s.id);
      const items = exists ? d.items.map((i) => (i.id === s.id ? s : i)) : [...d.items, s];
      return { items: items.sort((a, b) => a.sortOrder - b.sortOrder) };
    });

  async function toggle(s: ServiceView) {
    setToggling(s.id);
    try {
      upsert(await panelApi.services.update(s.id, { active: !s.active }));
      toast.success(
        s.active ? `“${s.name}” desativado: o bot deixa de oferecer.` : `“${s.name}” ativado.`,
      );
    } catch (e) {
      toast.error(errorMessage(e));
    } finally {
      setToggling(null);
    }
  }

  return (
    <PageContainer>
      <PageHeader
        title="Serviços"
        description="O que o bot oferece no agendamento, com duração e preço."
        actions={
          <Button icon={<IconPlus className="size-4" />} onClick={() => setEditing('new')}>
            Novo serviço
          </Button>
        }
      />
      <Card>
        {res.status === 'loading' && <LoadingState />}
        {res.status === 'error' && !res.data && (
          <ErrorState message={res.error} onRetry={res.retry} />
        )}
        {res.data && res.data.items.length === 0 && (
          <EmptyState
            icon={<IconTag />}
            title="Nenhum serviço cadastrado"
            description="Cadastre o primeiro serviço para o bot começar a agendar."
          />
        )}
        {res.data && res.data.items.length > 0 && (
          <Table label="Serviços">
            <THead>
              <tr>
                <Th>Serviço</Th>
                <Th className="text-right">Duração</Th>
                <Th className="text-right">Preço</Th>
                <Th>Ativo</Th>
                <Th>
                  <span className="sr-only">Ações</span>
                </Th>
              </tr>
            </THead>
            <TBody>
              {res.data.items.map((s) => (
                <Tr key={s.id}>
                  <Td className="min-w-56">
                    <p className={s.active ? 'font-medium' : 'font-medium text-stone-500'}>
                      {s.name} {!s.active && <Badge className="ml-1">Inativo</Badge>}
                    </p>
                    {s.description && <p className="text-xs text-stone-500">{s.description}</p>}
                  </Td>
                  <Td className="text-right whitespace-nowrap tabular-nums">
                    {s.durationMinutes} min
                  </Td>
                  <Td className="text-right whitespace-nowrap tabular-nums">
                    {s.price != null ? (
                      formatCurrency(s.price)
                    ) : (
                      <span className="text-stone-400">—</span>
                    )}
                  </Td>
                  <Td>
                    <Switch
                      checked={s.active}
                      disabled={toggling === s.id}
                      onChange={() => toggle(s)}
                      label={`${s.active ? 'Desativar' : 'Ativar'} ${s.name}`}
                    />
                  </Td>
                  <Td className="text-right">
                    <IconButton label={`Editar ${s.name}`} onClick={() => setEditing(s)}>
                      <IconEdit className="size-4" />
                    </IconButton>
                  </Td>
                </Tr>
              ))}
            </TBody>
          </Table>
        )}
      </Card>
      {editing && (
        <ServiceDialog
          key={editing === 'new' ? 'new' : editing.id}
          open
          service={editing === 'new' ? null : editing}
          onClose={() => setEditing(null)}
          onSaved={(s) => {
            upsert(s);
            setEditing(null);
          }}
        />
      )}
    </PageContainer>
  );
}
