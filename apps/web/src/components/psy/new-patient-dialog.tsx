'use client';

import { createContactRequestSchema, type ContactView } from '@rhrosa/contracts';
import { useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Field, Input } from '@/components/ui/field';
import { Alert } from '@/components/ui/states';
import { useToast } from '@/components/ui/toast';
import { ApiRequestError, errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';

/** Cadastro rápido de paciente: nome, telefone (WhatsApp) e e-mail opcional. */
export function NewPatientDialog({
  open,
  onClose,
  onCreated,
}: {
  open: boolean;
  onClose: () => void;
  onCreated: (patient: ContactView) => void;
}) {
  const toast = useToast();
  const [name, setName] = useState('');
  const [phone, setPhone] = useState('+55');
  const [email, setEmail] = useState('');
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setFormError(null);
    const parsed = createContactRequestSchema.safeParse({
      name,
      phone: phone.replace(/[\s()-]/g, ''),
      ...(email.trim() ? { email } : {}),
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
      const patient = await panelApi.contacts.create(parsed.data);
      toast.success('Paciente cadastrado.');
      setName('');
      setPhone('+55');
      setEmail('');
      onCreated(patient);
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
      title="Novo paciente"
      busy={saving}
      footer={
        <>
          <Button variant="secondary" onClick={onClose} disabled={saving}>
            Cancelar
          </Button>
          <Button type="submit" form="novo-paciente" loading={saving}>
            Cadastrar
          </Button>
        </>
      }
    >
      <form id="novo-paciente" onSubmit={(e) => void submit(e)} className="flex flex-col gap-4" noValidate>
        <Field label="Nome" error={errors['name']}>
          {(p) => <Input {...p} value={name} onChange={(e) => setName(e.target.value)} autoComplete="off" />}
        </Field>
        <Field label="Telefone (WhatsApp)" hint="Com DDI e DDD, ex.: +5511999990001" error={errors['phone']}>
          {(p) => <Input {...p} type="tel" value={phone} onChange={(e) => setPhone(e.target.value)} />}
        </Field>
        <Field label="E-mail (opcional)" hint="Usado para avisar o paciente das sessões." error={errors['email']}>
          {(p) => <Input {...p} type="email" value={email} onChange={(e) => setEmail(e.target.value)} />}
        </Field>
        {formError && <Alert tone="danger">{formError}</Alert>}
      </form>
    </Dialog>
  );
}
