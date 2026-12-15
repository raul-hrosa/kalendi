'use client';

import {
  createContactRequestSchema,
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
import { Alert } from '@/components/ui/states';
import { useToast } from '@/components/ui/toast';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';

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
  const [phone, setPhone] = useState(patient?.phone ?? '+55');
  const [email, setEmail] = useState(patient?.email ?? '');
  const [rule, setRule] = useState<PaymentRule | ''>(patient?.paymentRule ?? '');
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setFormError(null);
    const parsed = editing
      ? updateContactRequestSchema.safeParse({
          name,
          email: email.trim() ? email : null,
          paymentRule: rule || null,
        })
      : createContactRequestSchema.safeParse({
          name,
          phone: phone.replace(/[\s()-]/g, ''),
          ...(email.trim() ? { email } : {}),
          ...(rule ? { paymentRule: rule } : {}),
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
        setPhone('+55');
        setEmail('');
        setRule('');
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
      <form id="novo-paciente" onSubmit={(e) => void submit(e)} className="flex flex-col gap-4" noValidate>
        <Field label="Nome" error={errors['name']}>
          {(p) => <Input {...p} value={name} onChange={(e) => setName(e.target.value)} autoComplete="off" />}
        </Field>
        <Field label="Telefone (WhatsApp)" hint="Com DDI e DDD, ex.: +5511999990001" error={errors['phone']}>
          {(p) => (
            <Input {...p} type="tel" value={phone} disabled={editing} onChange={(e) => setPhone(e.target.value)} />
          )}
        </Field>
        <Field label="E-mail (opcional)" hint="Usado para avisar o paciente das sessões." error={errors['email']}>
          {(p) => <Input {...p} type="email" value={email} onChange={(e) => setEmail(e.target.value)} />}
        </Field>
        <Field
          label="Pagamento"
          hint="Quando a sessão realizada conta como paga. “Padrão” segue a regra das Configurações."
          error={errors['paymentRule']}
        >
          {(p) => (
            <Select {...p} value={rule} onChange={(e) => setRule(e.target.value as PaymentRule | '')}>
              <option value="">Usar o padrão da agenda</option>
              <option value="PAY_AT_SESSION">Paga na sessão</option>
              <option value="PAY_LATER">Paga depois</option>
            </Select>
          )}
        </Field>
        {formError && <Alert tone="danger">{formError}</Alert>}
      </form>
    </Dialog>
  );
}
