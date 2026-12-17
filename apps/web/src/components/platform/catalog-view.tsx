'use client';

import {
  catalogItemRequestSchema,
  type Catalog,
  type CatalogAddon,
  type CatalogFeature,
  type CatalogPlan,
} from '@rhrosa/contracts';
import { useState } from 'react';
import { parsePrice, priceText } from '@/lib/price';
import { platformApi } from './api';
import { errorMessage, useLoader } from './labels';
import { PageHeader } from './shell';
import {
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorState,
  Field,
  fmtMoney,
  Input,
  Loading,
  Modal,
  Notice,
  Switch,
} from './ui';

type Kind = 'plan' | 'addon';
type Item = CatalogPlan | CatalogAddon;
type Editing = { kind: Kind; item: Item | null } | null;

/** Planos e complementos: o que a plataforma vende, cadastrado sem deploy. */
export function CatalogPage() {
  const { data, error, loading, reload } = useLoader(() => platformApi.catalog(), []);
  const [editing, setEditing] = useState<Editing>(null);

  return (
    <>
      <PageHeader
        title="Planos"
        description="Planos, complementos e o que cada um libera. Mudar um preço vale só para novas contratações."
        actions={
          <Button variant="secondary" onClick={reload} loading={loading && Boolean(data)}>
            Atualizar
          </Button>
        }
      />
      {error && !data ? (
        <ErrorState message={errorMessage(error)} onRetry={reload} />
      ) : !data ? (
        <Loading />
      ) : (
        <div className="flex flex-col gap-6">
          <Section
            title="Planos"
            description="Cada plano aceita só os complementos marcados nele. Plano inativo não aparece para contratar, mas quem já tem continua com ele."
            kind="plan"
            items={data.plans}
            catalog={data}
            onNew={() => setEditing({ kind: 'plan', item: null })}
            onEdit={(item) => setEditing({ kind: 'plan', item })}
          />
          <Section
            title="Complementos"
            description="Somam-se à mensalidade de um plano que os aceita."
            kind="addon"
            items={data.addons}
            catalog={data}
            onNew={() => setEditing({ kind: 'addon', item: null })}
            onEdit={(item) => setEditing({ kind: 'addon', item })}
          />
        </div>
      )}
      {editing && data && (
        <ItemModal
          key={`${editing.kind}:${editing.item?.key ?? 'novo'}`}
          catalog={data}
          kind={editing.kind}
          item={editing.item}
          onClose={() => setEditing(null)}
          onSaved={() => {
            setEditing(null);
            reload();
          }}
        />
      )}
    </>
  );
}

function featureLabel(catalog: Catalog, key: string, quota: number | null) {
  const f = catalog.features.find((x) => x.key === key);
  const label = f?.label ?? key;
  return quota == null ? label : `${label}: ${quota}`;
}

function Section({
  title,
  description,
  kind,
  items,
  catalog,
  onNew,
  onEdit,
}: {
  title: string;
  description: string;
  kind: Kind;
  items: Item[];
  catalog: Catalog;
  onNew: () => void;
  onEdit: (item: Item) => void;
}) {
  return (
    <Card
      title={title}
      description={description}
      actions={
        <Button onClick={onNew}>{kind === 'plan' ? 'Novo plano' : 'Novo complemento'}</Button>
      }
    >
      {items.length === 0 ? (
        <EmptyState title="Nada cadastrado">Crie o primeiro com o botão acima.</EmptyState>
      ) : (
        <ul className="divide-y divide-slate-100">
          {items.map((item) => (
            <li key={item.key} className="flex flex-wrap items-start justify-between gap-3 py-3">
              <div className="min-w-0">
                <p className="flex flex-wrap items-center gap-2 font-medium text-slate-900">
                  {item.name}
                  <code className="rounded bg-slate-100 px-1.5 py-0.5 text-xs text-slate-600">
                    {item.key}
                  </code>
                  <Badge tone={item.active ? 'green' : 'slate'}>
                    {item.active ? 'Ativo' : 'Inativo'}
                  </Badge>
                </p>
                {item.description && (
                  <p className="mt-1 text-sm text-slate-600">{item.description}</p>
                )}
                <p className="mt-1 text-xs text-slate-500">
                  {item.features.length === 0
                    ? 'Não libera nenhum recurso'
                    : `Libera: ${item.features.map((f) => featureLabel(catalog, f.key, f.quota)).join(', ')}`}
                  {'addonKeys' in item &&
                    ` · ${item.addonKeys.length === 0 ? 'sem complementos' : `complementos: ${item.addonKeys.join(', ')}`}`}
                </p>
              </div>
              <div className="flex items-center gap-3">
                <span className="text-sm font-semibold text-slate-900">
                  {fmtMoney(item.monthlyPriceCents)}
                  <span className="font-normal text-slate-500"> /mês</span>
                </span>
                <Button variant="secondary" onClick={() => onEdit(item)}>
                  Editar
                </Button>
              </div>
            </li>
          ))}
        </ul>
      )}
    </Card>
  );
}

type FeatureState = Record<string, { on: boolean; quota: string }>;

function initialFeatures(features: CatalogFeature[], item: Item | null): FeatureState {
  const state: FeatureState = {};
  for (const f of features) {
    const grant = item?.features.find((g) => g.key === f.key);
    state[f.key] = { on: Boolean(grant), quota: grant?.quota != null ? String(grant.quota) : '' };
  }
  return state;
}

function ItemModal({
  catalog,
  kind,
  item,
  onClose,
  onSaved,
}: {
  catalog: Catalog;
  kind: Kind;
  item: Item | null;
  onClose: () => void;
  onSaved: () => void;
}) {
  const creating = item === null;
  const [key, setKey] = useState(item?.key ?? '');
  const [name, setName] = useState(item?.name ?? '');
  const [description, setDescription] = useState(item?.description ?? '');
  const [price, setPrice] = useState(item ? priceText(item.monthlyPriceCents / 100) : '');
  const [sortOrder, setSortOrder] = useState(item ? String(item.sortOrder) : '100');
  const [active, setActive] = useState(item?.active ?? true);
  const [addonKeys, setAddonKeys] = useState<string[]>(
    item && 'addonKeys' in item ? item.addonKeys : [],
  );
  const [features, setFeatures] = useState<FeatureState>(() =>
    initialFeatures(catalog.features, item),
  );
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function save() {
    const value = parsePrice(price);
    if (value === null || Number.isNaN(value)) {
      setError('Informe o valor mensal, por exemplo 19,90.');
      return;
    }
    const body = {
      key: key.trim(),
      name,
      description: description.trim() || null,
      monthlyPriceCents: Math.round(value * 100),
      active,
      sortOrder: Number(sortOrder),
      features: catalog.features
        .filter((f) => features[f.key]?.on)
        .map((f) =>
          f.kind === 'QUOTA'
            ? { key: f.key, quota: Number(features[f.key]!.quota) }
            : { key: f.key },
        ),
      ...(kind === 'plan' ? { addonKeys } : {}),
    };
    const parsed = catalogItemRequestSchema.safeParse(body);
    if (!parsed.success) {
      setError(parsed.error.issues[0]?.message ?? 'Confira os dados.');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const { key: chosen, ...rest } = parsed.data;
      if (kind === 'plan') {
        await (creating
          ? platformApi.catalogCreatePlan(parsed.data)
          : platformApi.catalogUpdatePlan(item.key, rest));
      } else {
        await (creating
          ? platformApi.catalogCreateAddon(parsed.data)
          : platformApi.catalogUpdateAddon(item.key, rest));
      }
      void chosen;
      onSaved();
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  }

  const label = kind === 'plan' ? 'plano' : 'complemento';

  return (
    <Modal
      open
      title={creating ? `Novo ${label}` : `Editar ${label}`}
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
      <div className="grid gap-3">
        {creating && (
          <Field label="Chave (não muda depois)">
            {(f) => (
              <Input
                {...f}
                value={key}
                maxLength={30}
                placeholder="PROFISSIONAL"
                onChange={(e) => setKey(e.target.value.toUpperCase())}
              />
            )}
          </Field>
        )}
        <Field label="Nome">
          {(f) => (
            <Input {...f} value={name} maxLength={60} onChange={(e) => setName(e.target.value)} />
          )}
        </Field>
        <Field label="Descrição (aparece para a psicóloga)">
          {(f) => (
            <Input
              {...f}
              value={description}
              maxLength={200}
              onChange={(e) => setDescription(e.target.value)}
            />
          )}
        </Field>
        <div className="grid grid-cols-2 gap-3">
          <Field label="Valor por mês (R$)">
            {(f) => (
              <Input
                {...f}
                value={price}
                inputMode="decimal"
                placeholder="19,90"
                onChange={(e) => setPrice(e.target.value)}
              />
            )}
          </Field>
          <Field label="Ordem na lista">
            {(f) => (
              <Input
                {...f}
                value={sortOrder}
                inputMode="numeric"
                onChange={(e) => setSortOrder(e.target.value)}
              />
            )}
          </Field>
        </div>
        <div className="flex items-center justify-between">
          <span className="text-sm text-slate-700">Disponível para contratar</span>
          <Switch checked={active} onChange={setActive} label="Disponível para contratar" />
        </div>

        <fieldset className="rounded-md border border-slate-200 p-3">
          <legend className="px-1 text-sm font-medium text-slate-700">Recursos que libera</legend>
          <p className="mb-2 text-xs text-slate-500">
            Hoje nenhum recurso é bloqueado por plano; isso entra quando cada recurso existir.
          </p>
          <div className="grid gap-2">
            {catalog.features.map((f) => {
              const state = features[f.key] ?? { on: false, quota: '' };
              return (
                <div key={f.key} className="flex flex-wrap items-center gap-3">
                  <label className="flex items-center gap-2 text-sm text-slate-700">
                    <input
                      type="checkbox"
                      checked={state.on}
                      onChange={(e) =>
                        setFeatures({ ...features, [f.key]: { ...state, on: e.target.checked } })
                      }
                    />
                    {f.label}
                  </label>
                  {f.kind === 'QUOTA' && state.on && (
                    <Input
                      aria-label={`Quantidade de ${f.label}`}
                      className="w-28"
                      value={state.quota}
                      inputMode="numeric"
                      placeholder="Quantidade"
                      onChange={(e) =>
                        setFeatures({ ...features, [f.key]: { ...state, quota: e.target.value } })
                      }
                    />
                  )}
                </div>
              );
            })}
          </div>
        </fieldset>

        {kind === 'plan' && (
          <fieldset className="rounded-md border border-slate-200 p-3">
            <legend className="px-1 text-sm font-medium text-slate-700">
              Complementos que aceita
            </legend>
            {catalog.addons.length === 0 ? (
              <p className="text-xs text-slate-500">
                Cadastre um complemento para poder escolher aqui.
              </p>
            ) : (
              <div className="grid gap-2">
                {catalog.addons.map((a) => (
                  <label key={a.key} className="flex items-center gap-2 text-sm text-slate-700">
                    <input
                      type="checkbox"
                      checked={addonKeys.includes(a.key)}
                      onChange={(e) =>
                        setAddonKeys(
                          e.target.checked
                            ? [...addonKeys, a.key]
                            : addonKeys.filter((k) => k !== a.key),
                        )
                      }
                    />
                    {a.name}{' '}
                    <span className="text-slate-500">({fmtMoney(a.monthlyPriceCents)}/mês)</span>
                  </label>
                ))}
              </div>
            )}
          </fieldset>
        )}

        {error && <Notice tone="error">{error}</Notice>}
      </div>
    </Modal>
  );
}
