'use client';

import { BRAZIL_TIMEZONES, suggestSlug, type CreateTenantResponse } from '@rhrosa/contracts';
import Link from 'next/link';
import { useEffect, useState, type FormEvent } from 'react';
import { platformApi, PlatformApiError } from './api';
import { errorMessage } from './labels';
import { PageHeader } from './shell';
import { Button, Card, CopyField, Field, Input, Notice, Select } from './ui';

const SLUG_RE = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;

/** Formulário "Nova empresa": cria a psicóloga com o modelo padrão e o link de convite da administradora. */
/** `initial` pré-preenche o formulário (vem de um pedido de parceria). */
export function NewTenantWizard({
  initial,
}: {
  initial?: { name?: string; adminName?: string; adminEmail?: string };
}) {
  const [name, setName] = useState(initial?.name ?? '');
  const [slug, setSlug] = useState('');
  const [slugTouched, setSlugTouched] = useState(false);
  const [timezone, setTimezone] = useState<string>('America/Sao_Paulo');
  const [adminName, setAdminName] = useState(initial?.adminName ?? '');
  const [adminEmail, setAdminEmail] = useState(initial?.adminEmail ?? '');

  const [errors, setErrors] = useState<Record<string, string>>({});
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [result, setResult] = useState<CreateTenantResponse | null>(null);

  useEffect(() => {
    if (!slugTouched) setSlug(suggestSlug(name));
  }, [name, slugTouched]);

  function validate() {
    const next: Record<string, string> = {};
    if (name.trim().length < 2) next['name'] = 'Informe o nome';
    if (slug.length < 3) next['slug'] = 'Use pelo menos 3 caracteres';
    else if (!SLUG_RE.test(slug))
      next['slug'] = 'Use só letras minúsculas, números e hífens (sem hífen no início ou no fim)';
    if (adminEmail.trim() && !/^\S+@\S+\.\S+$/.test(adminEmail.trim())) {
      next['adminEmail'] = 'E-mail inválido';
    }
    setErrors(next);
    return Object.keys(next).length === 0;
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!validate()) return;
    setSubmitting(true);
    setSubmitError(null);
    try {
      setResult(
        await platformApi.createTenant({
          name: name.trim(),
          slug,
          timezone,
          ...(adminEmail.trim()
            ? {
                firstAdmin: {
                  email: adminEmail.trim(),
                  ...(adminName.trim() ? { name: adminName.trim() } : {}),
                },
              }
            : {}),
        }),
      );
    } catch (err) {
      if (err instanceof PlatformApiError) {
        const slugError = err.fieldError('slug');
        if (slugError) {
          setErrors({ slug: err.code === 'CONFLICT' ? err.message : slugError });
          return;
        }
      }
      setSubmitError(errorMessage(err));
    } finally {
      setSubmitting(false);
    }
  }

  if (result) return <Done result={result} />;

  return (
    <>
      <PageHeader
        title="Nova empresa"
        back={{ href: '/platform/empresas', label: 'Empresas' }}
        description="Cria a psicóloga com o modelo padrão: sessão de 50 minutos, horário comercial e agenda pública."
      />
      <form onSubmit={submit} noValidate className="flex flex-col gap-6">
        <Card title="Dados da empresa">
          <div className="grid gap-4 md:grid-cols-2">
            <Field label="Nome" error={errors['name']}>
              {(p) => (
                <Input
                  {...p}
                  value={name}
                  autoFocus
                  maxLength={80}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="Ex.: Dra. Helena Souza"
                />
              )}
            </Field>
            <Field
              label="Endereço (slug)"
              hint={`Link de agendamento: /agenda/${slug || '…'}`}
              error={errors['slug']}
            >
              {(p) => (
                <Input
                  {...p}
                  value={slug}
                  maxLength={40}
                  onChange={(e) => {
                    setSlugTouched(true);
                    setSlug(e.target.value.toLowerCase());
                  }}
                />
              )}
            </Field>
            <Field label="Fuso horário">
              {(p) => (
                <Select {...p} value={timezone} onChange={(e) => setTimezone(e.target.value)}>
                  {BRAZIL_TIMEZONES.map((tz) => (
                    <option key={tz} value={tz}>
                      {tz.replace('America/', '').replace('_', ' ')}
                    </option>
                  ))}
                </Select>
              )}
            </Field>
          </div>
        </Card>
        <Card
          title="Primeira administradora"
          description="Ao concluir, o convite segue por e-mail para a administradora. O link também aparece aqui, como reserva."
        >
          <div className="grid gap-4 md:grid-cols-2">
            <Field label="Nome">
              {(p) => (
                <Input
                  {...p}
                  value={adminName}
                  maxLength={80}
                  onChange={(e) => setAdminName(e.target.value)}
                />
              )}
            </Field>
            <Field
              label="E-mail"
              hint="Deixe em branco para convidar depois."
              error={errors['adminEmail']}
            >
              {(p) => (
                <Input
                  {...p}
                  type="email"
                  autoComplete="off"
                  value={adminEmail}
                  onChange={(e) => setAdminEmail(e.target.value)}
                />
              )}
            </Field>
          </div>
        </Card>
        {submitError && <Notice tone="error">{submitError}</Notice>}
        <div className="flex justify-end">
          <Button type="submit" loading={submitting}>
            Criar empresa
          </Button>
        </div>
      </form>
    </>
  );
}

function Done({ result }: { result: CreateTenantResponse }) {
  return (
    <>
      <PageHeader
        title="Empresa criada"
        back={{ href: '/platform/empresas', label: 'Empresas' }}
        description={`${result.tenant.name} está pronta para uso.`}
      />
      <div className="flex flex-col gap-4">
        {result.invite ? (
          <Card
            title="Link de convite da primeira administradora"
            description={`Enviado por e-mail para ${result.invite.email}. Vale até ${new Date(result.invite.expiresAt).toLocaleString('pt-BR')} e só pode ser usado uma vez.`}
          >
            <CopyField label="Link de convite" value={result.invite.url} />
            <p className="mt-2 text-xs text-slate-500">
              Se o e-mail não chegar, copie este link e envie por outro canal. Ele não aparece de
              novo: para gerar outro, use a aba Usuários.
            </p>
          </Card>
        ) : (
          <Notice tone="info">
            Nenhuma administradora convidada. Convide pela aba Usuários da empresa.
          </Notice>
        )}
        <Card title="Agendamento público" description="Link para os pacientes marcarem sessão.">
          <CopyField label="Link de agendamento" value={result.publicBookingUrl} />
        </Card>
        <div className="flex flex-wrap gap-2">
          <Link
            href={`/platform/empresas/${result.tenant.id}`}
            className="inline-flex items-center rounded-md bg-brand-600 px-4 py-2 text-sm font-medium text-white hover:bg-brand-700"
          >
            Abrir a empresa
          </Link>
          <Link
            href="/platform/empresas"
            className="inline-flex items-center rounded-md border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-800 hover:bg-slate-50"
          >
            Voltar à lista
          </Link>
        </div>
      </div>
    </>
  );
}
