/**
 * Demonstração do psicólogo: pacientes, séries semanais e cinco semanas de histórico, com uma
 * falta e dois pagamentos pendentes. Todas as datas são relativas ao dia atual, então a agenda
 * e o painel nunca ficam vazios nem com sessões vencidas "confirmadas".
 */
import { addDays, localDate, zonedTimeToUtc } from '@rhrosa/engine';
import type { BasePrismaClient } from './client.js';

type Tx = Parameters<Parameters<BasePrismaClient['$transaction']>[0]>[0];

interface DemoPatient {
  name: string;
  phone: string;
  email: string;
  /** Dia da semana ISO (1 = segunda) e horário local da série; `null` = sem série. */
  series: { weekday: number; startTime: string; modality: 'IN_PERSON' | 'ONLINE' } | null;
}

const PATIENTS: DemoPatient[] = [
  { name: 'Marina Alves', phone: '+5511999990001', email: 'marina@exemplo.com', series: { weekday: 1, startTime: '09:00', modality: 'IN_PERSON' } },
  { name: 'Rafael Mendes', phone: '+5511999990002', email: 'rafael@exemplo.com', series: { weekday: 2, startTime: '14:00', modality: 'ONLINE' } },
  { name: 'Camila Duarte', phone: '+5511999990003', email: 'camila@exemplo.com', series: { weekday: 2, startTime: '16:00', modality: 'IN_PERSON' } },
  { name: 'Bruno Teixeira', phone: '+5511999990004', email: 'bruno@exemplo.com', series: { weekday: 4, startTime: '10:00', modality: 'ONLINE' } },
  { name: 'Letícia Prado', phone: '+5511999990005', email: 'leticia@exemplo.com', series: { weekday: 5, startTime: '15:00', modality: 'IN_PERSON' } },
  { name: 'Paulo Nogueira', phone: '+5511999990006', email: 'paulo@exemplo.com', series: null },
];

/** Pedidos do link público aguardando aprovação: pacientes novos, na quarta-feira da semana que vem. */
const PENDING_REQUESTS = [
  { name: 'Aline Correia', phone: '+5511999990011', email: 'aline@exemplo.com', time: '10:00', modality: 'ONLINE' as const },
  { name: 'Diego Ramos', phone: '+5511999990012', email: 'diego@exemplo.com', time: '15:00', modality: 'IN_PERSON' as const },
];

/** Semanas de histórico e de agenda futura geradas em cada série. */
const WEEKS_BACK = 5;
const WEEKS_AHEAD = 3;

function mondayOf(date: string): string {
  const [y, m, d] = date.split('-').map(Number) as [number, number, number];
  const iso = new Date(Date.UTC(y, m - 1, d)).getUTCDay() || 7;
  return addDays(date, -(iso - 1));
}

export async function resetPsychologistDemo(tx: Tx, tenantId: string, now: Date) {
  const tenant = await tx.tenant.findUniqueOrThrow({ where: { id: tenantId } });
  const service = await tx.service.findFirstOrThrow({
    where: { tenantId, active: true },
    orderBy: { sortOrder: 'asc' },
  });
  const tz = tenant.timezone;
  const monday = mondayOf(localDate(now, tz));
  const durationMs = service.durationMinutes * 60_000;

  const contacts = [];
  for (const p of PATIENTS) {
    contacts.push(
      await tx.contact.create({ data: { tenantId, name: p.name, phone: p.phone, email: p.email } }),
    );
  }

  let appointments = 0;
  let series = 0;
  // A sessão mais recente já realizada de Rafael e de Bruno fica sem pagamento (dois a receber).
  const leaveUnpaid = new Set(['Rafael Mendes', 'Bruno Teixeira']);

  for (const [i, p] of PATIENTS.entries()) {
    const contact = contacts[i]!;
    if (!p.series) {
      // Paciente avulso: uma sessão realizada e paga na semana passada.
      const day = addDays(monday, -7 + 2);
      const scheduledAt = zonedTimeToUtc(day, '11:00', tz);
      await tx.appointment.create({
        data: {
          tenantId,
          contactId: contact.id,
          serviceId: service.id,
          source: 'ADMIN',
          scheduledAt,
          endsAt: new Date(scheduledAt.getTime() + durationMs),
          status: 'COMPLETED',
          paid: true,
        },
      });
      appointments++;
      continue;
    }

    const startsOn = addDays(monday, -WEEKS_BACK * 7 + (p.series.weekday - 1));
    const total = WEEKS_BACK + 1 + WEEKS_AHEAD;
    const created = await tx.appointmentSeries.create({
      data: {
        tenantId,
        contactId: contact.id,
        serviceId: service.id,
        weekday: p.series.weekday,
        startTime: p.series.startTime,
        modality: p.series.modality,
        startsOn: new Date(`${startsOn}T00:00:00Z`),
        sessionCount: total,
      },
    });
    series++;

    const rows = [];
    for (let w = 0; w < total; w++) {
      const scheduledAt = zonedTimeToUtc(addDays(startsOn, w * 7), p.series.startTime, tz);
      rows.push({ w, scheduledAt, endsAt: new Date(scheduledAt.getTime() + durationMs) });
    }
    const past = rows.filter((x) => x.endsAt < now);
    const lastPast = past[past.length - 1];
    const noShowWeek = p.name === 'Camila Duarte' ? past[Math.max(0, past.length - 3)] : undefined;
    // Uma sessão futura de Marina não acontecerá (feriado), para a agenda mostrar a exceção.
    const holiday =
      p.name === 'Marina Alves' ? rows.find((x) => x.scheduledAt > now && x.w === WEEKS_BACK + 2) : undefined;

    for (const row of rows) {
      const isPast = row.endsAt < now;
      const base = {
        tenantId,
        contactId: contact.id,
        serviceId: service.id,
        seriesId: created.id,
        source: 'ADMIN' as const,
        scheduledAt: row.scheduledAt,
        endsAt: row.endsAt,
        modality: p.series.modality,
        meetUrl: p.series.modality === 'ONLINE' ? 'https://meet.google.com/abc-defg-hij' : null,
      };
      if (row === holiday) {
        await tx.appointment.create({
          data: { ...base, status: 'CANCELLED', cancelledAt: now, cancelReason: 'Feriado' },
        });
      } else if (!isPast) {
        await tx.appointment.create({ data: { ...base, status: 'CONFIRMED' } });
      } else if (row === noShowWeek) {
        await tx.appointment.create({ data: { ...base, status: 'NO_SHOW' } });
      } else {
        await tx.appointment.create({
          data: {
            ...base,
            status: 'COMPLETED',
            paid: !(row === lastPast && leaveUnpaid.has(p.name)),
          },
        });
      }
      appointments++;
    }
  }

  // Link público ligado, com dois pedidos para o psicólogo aprovar ou recusar.
  await tx.tenantSettings.update({ where: { tenantId }, data: { publicBookingEnabled: true } });
  const requestDay = addDays(monday, 7 + 2);
  for (const r of PENDING_REQUESTS) {
    const contact = await tx.contact.create({
      data: { tenantId, name: r.name, phone: r.phone, email: r.email },
    });
    contacts.push(contact);
    const scheduledAt = zonedTimeToUtc(requestDay, r.time, tz);
    await tx.appointment.create({
      data: {
        tenantId,
        contactId: contact.id,
        serviceId: service.id,
        source: 'PUBLIC_LINK',
        scheduledAt,
        endsAt: new Date(scheduledAt.getTime() + durationMs),
        status: 'PENDING',
        modality: r.modality,
      },
    });
    appointments++;
  }

  return { contacts: contacts.length, conversations: 0, messages: 0, appointments, series };
}
