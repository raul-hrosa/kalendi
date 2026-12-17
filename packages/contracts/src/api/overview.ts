import { z } from 'zod';
import { appointmentSchema } from './appointments.js';
import { localDateSchema } from './common.js';

const count = z.number().int().min(0);

/** Indicadores do painel do psicólogo. Valores em centavos, a partir de `Service.price`. */
export const overviewSchema = z.object({
  timezone: z.string(),
  kpis: z.object({
    sessionsToday: count,
    sessionsThisWeek: count,
    sessionsPrevWeek: count,
    /** Realizadas ÷ (realizadas + faltas) nos últimos 30 dias; 100 sem histórico. */
    attendance30d: z.object({
      percent: z.number().int().min(0).max(100),
      noShows: count,
      total: count,
    }),
    /** Sessões realizadas ainda não pagas. */
    receivable: z.object({ cents: count, count }),
  }),
  /** 8 semanas (de 5 atrás a 2 à frente), cada uma começando na segunda-feira. */
  weekly: z.array(z.object({ weekStart: localDateSchema, completed: count, scheduled: count })),
  today: z.array(appointmentSchema),
  /** Até 4 sessões confirmadas depois de hoje. */
  next: z.array(appointmentSchema),
  /** Pedidos do link público aguardando aprovação (até 5, os mais antigos primeiro). */
  pendingRequests: z.object({ count, items: z.array(appointmentSchema) }),
  finance: z.object({
    month: z.string().regex(/^\d{4}-\d{2}$/),
    receivedCents: count,
    receivableCents: count,
    forecastCents: count,
  }),
});
export type Overview = z.infer<typeof overviewSchema>;
