'use client';

import {
  createContactRequestSchema,
  formatBrPhoneInput,
  normalizeBrPhone,
  updateContactRequestSchema,
  type ContactView,
  type CreateContactRequest,
  type PaymentRule,
  type UpdateContactRequest,
} from '@rhrosa/contracts';
import { useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Field, Input, Select } from '@/components/ui/field';
import { EmailInput, NameInput, PhoneInput } from '@/components/ui/inputs';
import { Alert } from '@/components/ui/states';
import { useToast } from '@/components/ui/toast';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';
import { parsePrice, priceText } from '@/lib/price';
import { check, useTouched } from '@/lib/validate';

/**
 * Cadastro rápido de paciente: nome, telefone (WhatsApp), e-mail opcional e regra de pagamento.
 * Com `patient`, edita: o telefone identifica o paciente e não muda.
 */
export function NewPatientDialog({
  open,
  onClose,
  onCreated,
  patient,
}: {
  open: boolean;
  onClose: () => void;
  onCreated: (patient: ContactView) => void;
  patient?: ContactView;
}) {
  const toast = useToast();
  const editing = patient !== undefined;
  const [name, setName] = useState(patient?.name ?? '');
  const [phone, setPhone] = useState(patient ? formatBrPhoneInput(patient.phone) : '');
  const [email, setEmail] = useState(patient?.email ?? '');
  const [rule, setRule] = useState<PaymentRule | ''>(patient?.paymentRule ?? '');
  const [price, setPrice] = useState(priceText(patient?.sessionPrice ?? null));
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const { touched, touch, touchAll } = useTouched();
  const live: Record<string, string | undefined> = {
    name: check.name(name),
    phone: editing ? undefined : check.phone(phone),
    email: check.email(email, false),
  };
  const shown = (k: string) => (touched[k] ? (live[k] ?? errors[k]) : errors[k]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setFormError(null);
    if (Object.values(live).some(Boolean)) {
      touchAll(['name', 'phone', 'email']);
      return;
    }
    const sessionPrice = parsePrice(price);
    if (Number.isNaN(sessionPrice)) {
      setErrors({ sessionPrice: 'Use um valor como 150 ou 150,00' });
      return;
    }
    const parsed = editing
      ? updateContactRequestSchema.safeParse({
          name,
          email: email.trim() ? email : null,
          paymentRule: rule || null,
          sessionPrice,
        })
      : createContactRequestSchema.safeParse({
          name,
          phone: normalizeBrPhone(phone) ?? '',
          ...(email.trim() ? { email } : {}),
          ...(rule ? { paymentRule: rule } : {}),
          ...(sessionPrice !== null ? { sessionPrice } : {}),
        });
    if (!parsed.success) {
      const next: Record<string, string> = {};
      for (const issue of parsed.error.issues) next[String(issue.path[0])] ??= issue.message;
      setErrors(next);
      return;
    }
    setErrors({});
    setSaving(true);
    try {
      const saved = patient
        ? await panelApi.contacts.update(patient.id, parsed.data as UpdateContactRequest)
        : await panelApi.contacts.create(parsed.data as CreateContactRequest);
      toast.success(patient ? 'Paciente atualizado.' : 'Paciente cadastrado.');
      if (!patient) {
        setName('');
        setPhone('');
        setEmail('');
        setRule('');
        setPrice('');
      }
      onCreated(saved);
    } catch (err) {
      if (err instanceof ApiRequestError && Object.keys(err.fieldErrors()).length > 0) {
        setErrors(err.fieldErrors());
      } else {
        setFormError(errorMessage(err));
      }
    } finally {
      setSaving(false);
    }
  }

  return (
    <Dialog
      open={open}
      onClose={onClose}
      title={editing ? 'Editar paciente' : 'Novo paciente'}
      busy={saving}
      footer={
        <>
          <Button variant="secondary" onClick={onClose} disabled={saving}>
            Cancelar
          </Button>
          <Button type="submit" form="novo-paciente" loading={saving}>
            {editing ? 'Salvar' : 'Cadastrar'}
          </Button>
        </>
      }
    >
      <form
        id="novo-paciente"
        onSubmit={(e) => void submit(e)}
        className="flex flex-col gap-4"
        noValidate
      >
        <Field label="Nome" error={shown('name')}>
          {(p) => (
            <NameInput
              {...p}
              value={name}
              onValueChange={setName}
              onBlur={() => touch('name')}
              autoComplete="off"
            />
          )}
        </Field>
        <Field
          label="Telefone (WhatsApp)"
          hint="DDD e número, ex.: (11) 99999-0001"
          error={shown('phone')}
        >
          {(p) => (
            <PhoneInput
              {...p}
              value={phone}
              disabled={editing}
              onValueChange={setPhone}
              onBlur={() => touch('phone')}
            />
          )}
        </Field>
        <Field
          label="E-mail (opcional)"
          hint="Usado para avisar o paciente das sessões."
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
        <Field
          label="Pagamento"
          hint="Quando a sessão realizada conta como paga. “Padrão” segue a regra das Configurações."
          error={errors['paymentRule']}
        >
          {(p) => (
            <Select
              {...p}
              value={rule}
              onChange={(e) => setRule(e.target.value as PaymentRule | '')}
            >
              <option value="">Usar o padrão da agenda</option>
              <option value="PAY_AT_SESSION">Paga na sessão</option>
              <option value="PAY_LATER">Paga depois</option>
            </Select>
          )}
        </Field>
        <Field
          label="Valor da sessão deste paciente (R$, opcional)"
          hint="Deixe vazio para usar o valor padrão das Configurações. Vale para as sessões ainda não realizadas."
          error={errors['sessionPrice']}
        >
          {(p) => (
            <Input
              {...p}
              inputMode="decimal"
              value={price}
              onChange={(e) => setPrice(e.target.value)}
            />
          )}
        </Field>
        {formError && <Alert tone="danger">{formError}</Alert>}
      </form>
    </Dialog>
  );
}
