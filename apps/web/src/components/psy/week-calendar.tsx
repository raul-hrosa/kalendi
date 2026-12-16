'use client';

import type { AppointmentView } from '@rhrosa/contracts';
import { useEffect, useMemo, useState } from 'react';
import { cn } from '@/components/ui/cn';
import { addDays, contactLabel, formatLocalDate, formatTime, localDateOf } from '@/lib/format';

const HOUR_PX = 56;
const DEFAULT_START = 8;
const DEFAULT_END = 19;
const LUNCH = { from: 12, to: 14 };

const toMinutes = (hhmm: string) => {
  const [h, m] = hhmm.split(':').map(Number) as [number, number];
  return h * 60 + m;
};

/** Online e presencial têm cor própria (azul e lavanda); a situação só muda o que foge do normal. */
function blockStyle(a: AppointmentView): string {
  switch (a.status) {
    case 'PENDING':
      return 'border border-dashed border-amber-600 bg-amber-100 text-amber-950';
    case 'NO_SHOW':
      return 'border-l-[3px] border-red-700 bg-red-100 text-red-950';
    case 'CANCELLED':
    case 'DECLINED':
    case 'EXPIRED':
      return 'border border-dashed border-stone-300 bg-stone-50 text-stone-500 line-through';
    default:
      return a.modality === 'ONLINE'
        ? 'border-l-[3px] border-sky-600 bg-sky-100 text-sky-950'
        : 'border-l-[3px] border-brand-600 bg-brand-100 text-brand-900';
  }
}

const LEGEND: { label: string; dot: string }[] = [
  { label: 'Online', dot: 'bg-sky-600' },
  { label: 'Presencial', dot: 'bg-brand-600' },
  { label: 'Pedido a aprovar', dot: 'bg-amber-600' },
  { label: 'Faltou', dot: 'bg-red-700' },
];

/** Grade da semana (segunda a sexta; sábado e domingo só se houver sessão), com a linha de agora. */
export function WeekCalendar({
  appointments,
  weekStart,
  timezone,
  onSelect,
  selectedId,
}: {
  appointments: AppointmentView[];
  weekStart: string;
  timezone: string;
  onSelect: (id: string) => void;
  selectedId: string | null;
}) {
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const timer = setInterval(() => setNow(new Date()), 60_000);
    return () => clearInterval(timer);
  }, []);

  const placed = useMemo(
    () =>
      appointments.map((a) => ({
        a,
        day: localDateOf(a.scheduledAt, timezone),
        start: toMinutes(formatTime(a.scheduledAt, timezone)),
        end: toMinutes(formatTime(a.endsAt, timezone)),
      })),
    [appointments, timezone],
  );

  const weekendUsed = placed.some((p) => p.day >= addDays(weekStart, 5));
  const days = Array.from({ length: weekendUsed ? 7 : 5 }, (_, i) => addDays(weekStart, i));
  const startHour = Math.min(DEFAULT_START, ...placed.map((p) => Math.floor(p.start / 60)));
  const endHour = Math.max(DEFAULT_END, ...placed.map((p) => Math.ceil(p.end / 60)));
  const hours = Array.from({ length: endHour - startHour }, (_, i) => startHour + i);
  const today = localDateOf(now, timezone);
  const nowMinutes = toMinutes(formatTime(now.toISOString(), timezone));
  const top = (minutes: number) => ((minutes - startHour * 60) / 60) * HOUR_PX;

  return (
    <div className="overflow-x-auto rounded-xl border border-stone-200/70 bg-white shadow-[0_1px_3px_rgb(31_45_40/0.05)]">
      <div className="min-w-[680px]">
        <ul className="flex flex-wrap gap-x-5 gap-y-1 px-5 pt-4 pb-1 text-[13px] text-stone-600">
          {LEGEND.map((l) => (
            <li key={l.label} className="flex items-center gap-2">
              <span aria-hidden className={cn('size-2.5 rounded-full', l.dot)} />
              {l.label}
            </li>
          ))}
        </ul>
        <div className="grid border-b border-stone-200" style={{ gridTemplateColumns: `3.5rem repeat(${days.length}, minmax(0, 1fr))` }}>
          <div />
          {days.map((d) => (
            <div key={d} className="flex items-center justify-center gap-2 px-2 py-3 text-center">
              <p className={cn('text-sm font-medium capitalize', d === today ? 'text-brand-800' : 'text-stone-600')}>
                {formatLocalDate(d, { short: true }).split(',')[0]?.replace('.', '')}
              </p>
              <p
                className={cn(
                  'min-w-8 rounded-(--radius-pill) px-1.5 py-0.5 text-lg font-semibold tabular-nums',
                  d === today ? 'bg-brand-600 text-white' : 'text-stone-900',
                )}
              >
                {d.slice(8)}
              </p>
            </div>
          ))}
        </div>
        <div className="relative grid" style={{ gridTemplateColumns: `3.5rem repeat(${days.length}, minmax(0, 1fr))`, height: hours.length * HOUR_PX }}>
          <div className="relative">
            {hours.map((h) => (
              <span
                key={h}
                className="absolute right-2 -translate-y-1/2 text-[11px] text-stone-500 tabular-nums"
                style={{ top: (h - startHour) * HOUR_PX + (h === startHour ? 8 : 0) }}
              >
                {String(h).padStart(2, '0')}:00
              </span>
            ))}
          </div>
          {days.map((d) => (
            <div key={d} className={cn('relative border-l border-stone-100', d === today && 'bg-brand-50/50')}>
              {hours.map((h) => (
                <div key={h} className="absolute inset-x-0 border-t border-stone-100" style={{ top: (h - startHour) * HOUR_PX }} />
              ))}
              {LUNCH.from >= startHour && LUNCH.to <= endHour && (
                <div
                  aria-hidden
                  className="absolute inset-x-0 bg-stone-100/70"
                  style={{ top: top(LUNCH.from * 60), height: (LUNCH.to - LUNCH.from) * HOUR_PX }}
                />
              )}
              {d === today && nowMinutes >= startHour * 60 && nowMinutes <= endHour * 60 && (
                <div aria-hidden className="pointer-events-none absolute inset-x-0 z-20 flex items-center" style={{ top: top(nowMinutes) }}>
                  <span className="-ml-1 size-2.5 rounded-full bg-red-600" />
                  <span className="h-0.5 flex-1 bg-red-600" />
                </div>
              )}
              {placed
                .filter((p) => p.day === d)
                .map(({ a, start, end }) => (
                  <button
                    key={a.id}
                    type="button"
                    onClick={() => onSelect(a.id)}
                    aria-pressed={selectedId === a.id}
                    aria-label={`${contactLabel(a.contact)}, ${formatTime(a.scheduledAt, timezone)}, ${a.status === 'CANCELLED' ? 'não acontecerá' : a.status === 'COMPLETED' ? 'realizada' : a.status === 'NO_SHOW' ? 'faltou' : 'confirmada'}`}
                    className={cn(
                      'absolute inset-x-1 overflow-hidden rounded-lg px-2 py-1 text-left text-xs transition-shadow hover:shadow-md focus-visible:outline-2 focus-visible:outline-brand-600',
                      a.status === 'CANCELLED' ? 'z-0' : 'z-10',
                      blockStyle(a),
                      selectedId === a.id && 'ring-2 ring-brand-600',
                    )}
                    style={{ top: top(start) + 1, height: Math.max(26, ((end - start) / 60) * HOUR_PX - 2) }}
                  >
                    <span className="block truncate font-semibold">{contactLabel(a.contact)}</span>
                    <span className="block truncate tabular-nums opacity-80">
                      {formatTime(a.scheduledAt, timezone)}
                      {a.modality === 'ONLINE' ? ', online' : ''}
                      {a.status === 'COMPLETED' ? (a.paid ? ', realizada' : ', a receber') : ''}
                    </span>
                  </button>
                ))}
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}
