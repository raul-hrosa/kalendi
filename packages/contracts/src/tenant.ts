import { z } from 'zod';

export const WEEKDAYS = ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'] as const;
export type Weekday = (typeof WEEKDAYS)[number];

const hhmm = z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/, 'Use o formato HH:MM');

export const timeRangeSchema = z
  .object({ start: hhmm, end: hhmm })
  .refine((r) => r.start < r.end, 'O início precisa ser antes do fim');
export type TimeRange = z.infer<typeof timeRangeSchema>;

const dayRangesSchema = z
  .array(timeRangeSchema)
  .max(6)
  .refine((ranges) => {
    const sorted = [...ranges].sort((a, b) => a.start.localeCompare(b.start));
    return sorted.every((r, i) => i === 0 || sorted[i - 1]!.end <= r.start);
  }, 'Os blocos do dia não podem se sobrepor');

/**
 * Horário de funcionamento por dia da semana (spec 3.2). Pausas, como o almoço,
 * são representadas como dois blocos no mesmo dia. Dia vazio = fechado.
 */
export const businessHoursSchema = z.object(
  Object.fromEntries(WEEKDAYS.map((d) => [d, dayRangesSchema])) as Record<
    Weekday,
    typeof dayRangesSchema
  >,
);
export type BusinessHours = z.infer<typeof businessHoursSchema>;
