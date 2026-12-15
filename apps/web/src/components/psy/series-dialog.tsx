'use client';

import type { ContactListItem, SeriesResult, ServiceView } from '@rhrosa/contracts';
import { useEffect, useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Field, Input, Select } from '@/components/ui/field';
import { Alert } from '@/components/ui/states';
import { useToast } from '@/components/ui/toast';
import { contactLabel, formatLocalDate } from '@/lib/format';
import { errorMessage } from '@/lib/http';
import { panelApi } from '@/lib/panel-api';
import { NewPatientDialog } from './new-patient-dialog';

const WEEKDAYS = ['Segunda', 'Terça', 'Quarta', 'Quinta', 'Sexta', 'Sábado', 'Domingo'];
const REASON_LABEL = {
  BUSY: 'horário ocupado',
  OUTSIDE_HOURS: 'fora do expediente',
  PAST: 'data já passou',
} as const;

/** Cria um atendimento recorrente semanal: paciente, dia, horário, modalidade e quantidade de sessões. */
export function SeriesDialog({
  open,
  onClose,
  onCreated,
  defaultContactId,
}: {
  open: boolean;
  onClose: () => void;
  onCreated: (result: SeriesResult) => void;
  defaultContactId?: string;
}) {
  const toast = useToast();
  const [patients, setPatients] = useState<ContactListItem[] | null>(null);
  const [service, setService] = useState<ServiceView | null>(null);
  const [contactId, setContactId] = useState(defaultContactId ?? '');
  const [weekday, setWeekday] = useState(1);
  const [startTime, setStartTime] = useState('09:00');
  const [modality, setModality] = useState<'IN_PERSON' | 'ONLINE'>('IN_PERSON');
  const [count, setCount] = useState(12);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<SeriesResult | null>(null);
  const [newPatient, setNewPatient] = useState(false);

  useEffect(() => {
    if (!open) return;
    setResult(null);
    setError(null);
    panelApi.contacts
      .list({ limit: 100 })
      .then((page) => {
        setPatients(page.items);
        setContactId((current) => current || defaultContactId || page.items[0]?.id || '');
      })
      .catch((e) => setError(errorMessage(e)));
    panelApi.services
      .list()
      .then((list) => setService(list.items.find((s) => s.active) ?? null))
      .catch((e) => setError(errorMessage(e)));
  }, [open, defaultContactId]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!contactId || !service) return;
    setSaving(true);
    setError(null);
    try {
      const res = await panelApi.series.create({
        contactId,
        serviceId: service.id,
        weekday,
        startTime,
        modality,
        count,
      });
      setResult(res);
      onCreated(res);
      if (res.created.length > 0) toast.success(`${res.created.length} sessões criadas.`);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setSaving(false);
    }
  }

  return (
    <>
      <Dialog
        open={open}
        onClose={onClose}
        title="Novo atendimento recorrente"
        description="Cada data vira uma sessão independente: dá para remarcar ou cancelar só uma."
        busy={saving}
        footer={
          result ? (
            <Button onClick={onClose}>Concluir</Button>
          ) : (
            <>
              <Button variant="secondary" onClick={onClose} disabled={saving}>
                Cancelar
              </Button>
              <Button type="submit" form="nova-serie" loading={saving} disabled={!contactId || !service}>
                Criar atendimento
              </Button>
            </>
          )
        }
      >
        {result ? (
          <div className="flex flex-col gap-3">
            <Alert tone={result.created.length > 0 ? 'success' : 'warning'}>
              {result.created.length > 0
                ? `${result.created.length} sessões criadas.`
                : 'Nenhuma sessão foi criada.'}
              {result.skipped.length > 0 && ` ${result.skipped.length} horários foram pulados.`}
            </Alert>
            {result.skipped.length > 0 && (
              <ul className="max-h-40 overflow-y-auto rounded-lg border border-stone-200 p-2 text-sm text-stone-700">
                {result.skipped.map((s) => (
                  <li key={s.date} className="flex justify-between gap-3 py-0.5">
                    <span>{formatLocalDate(s.date, { short: true, year: true })}</span>
                    <span className="text-stone-500">{REASON_LABEL[s.reason]}</span>
                  </li>
                ))}
              </ul>
            )}
          </div>
        ) : (
          <form id="nova-serie" onSubmit={(e) => void submit(e)} className="flex flex-col gap-4">
            <Field label="Paciente">
              {(p) => (
                <div className="flex gap-2">
                  <Select {...p} value={contactId} onChange={(e) => setContactId(e.target.value)}>
                    {patients === null && <option value="">Carregando…</option>}
                    {patients?.length === 0 && <option value="">Nenhum paciente cadastrado</option>}
                    {patients?.map((c) => (
                      <option key={c.id} value={c.id}>
                        {contactLabel(c)}
                      </option>
                    ))}
                  </Select>
                  <Button variant="secondary" onClick={() => setNewPatient(true)}>
                    Novo
                  </Button>
                </div>
              )}
            </Field>
            <div className="grid grid-cols-2 gap-3">
              <Field label="Dia da semana">
                {(p) => (
                  <Select {...p} value={weekday} onChange={(e) => setWeekday(Number(e.target.value))}>
                    {WEEKDAYS.map((label, i) => (
                      <option key={label} value={i + 1}>
                        {label}
                      </option>
                    ))}
                  </Select>
                )}
              </Field>
              <Field label="Horário" hint="Horário de início da sessão.">
                {(p) => <Input {...p} type="time" value={startTime} onChange={(e) => setStartTime(e.target.value)} required />}
              </Field>
              <Field label="Modalidade">
                {(p) => (
                  <Select {...p} value={modality} onChange={(e) => setModality(e.target.value as 'IN_PERSON' | 'ONLINE')}>
                    <option value="IN_PERSON">Presencial</option>
                    <option value="ONLINE">Online</option>
                  </Select>
                )}
              </Field>
              <Field label="Quantidade de sessões" hint="De 1 a 52.">
                {(p) => (
                  <Input {...p} type="number" min={1} max={52} value={count} onChange={(e) => setCount(Math.min(52, Math.max(1, Number(e.target.value) || 1)))} />
                )}
              </Field>
            </div>
            {error && <Alert tone="danger">{error}</Alert>}
          </form>
        )}
      </Dialog>
      <NewPatientDialog
        open={newPatient}
        onClose={() => setNewPatient(false)}
        onCreated={(patient) => {
          setNewPatient(false);
          setPatients((list) => [
            { ...patient, conversationCount: 0, appointmentCount: 0, nextSessionAt: null, completedCount: 0, receivable: { cents: 0, count: 0 }, seriesLabel: null },
            ...(list ?? []),
          ]);
          setContactId(patient.id);
        }}
      />
    </>
  );
}
