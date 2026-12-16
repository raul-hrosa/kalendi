'use client';

import type { Overview } from '@rhrosa/contracts';
import { useState } from 'react';
import { cn } from '@/components/ui/cn';
import { Table, TBody, Td, Th, THead, Tr } from '@/components/ui/table';
import { formatLocalDate } from '@/lib/format';

/** Dois passos do mesmo periwinkle (validados com o dataviz): realizadas mais escura que agendadas. */
const COMPLETED = '#2f7360';
const SCHEDULED = '#9cc7b8';

const dayMonth = (weekStart: string) => formatLocalDate(weekStart, { short: true });

/** Sessões por semana: realizadas e agendadas, com dica ao passar o mouse e tabela alternativa. */
export function WeeklyChart({
  weeks,
  currentWeekStart,
}: {
  weeks: Overview['weekly'];
  currentWeekStart: string;
}) {
  const [asTable, setAsTable] = useState(false);
  const [active, setActive] = useState<number | null>(null);
  const max = Math.max(1, ...weeks.map((w) => w.completed + w.scheduled));
  const empty = weeks.every((w) => w.completed + w.scheduled === 0);
  // Média das semanas já encerradas (a atual ainda está em andamento).
  const past = weeks.filter((w) => w.weekStart < currentWeekStart);
  const average = past.length ? past.reduce((n, w) => n + w.completed + w.scheduled, 0) / past.length : 0;
  const showAverage = !empty && average > 0;

  return (
    <div>
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <ul className="flex items-center gap-4 text-xs text-stone-600">
          <li className="flex items-center gap-1.5">
            <span aria-hidden className="size-2.5 rounded-sm" style={{ background: COMPLETED }} />
            Realizadas
          </li>
          <li className="flex items-center gap-1.5">
            <span aria-hidden className="size-2.5 rounded-sm" style={{ background: SCHEDULED }} />
            Agendadas
          </li>
          {showAverage && (
            <li className="flex items-center gap-1.5">
              <span aria-hidden className="w-4 border-t-2 border-dashed border-red-700" />
              Média de {Math.round(average)} por semana
            </li>
          )}
        </ul>
        <button
          type="button"
          onClick={() => setAsTable((v) => !v)}
          aria-pressed={asTable}
          className="rounded-md px-2 py-1 text-xs font-medium text-brand-700 hover:bg-brand-50 focus-visible:outline-2 focus-visible:outline-brand-600"
        >
          {asTable ? 'Ver como gráfico' : 'Ver como tabela'}
        </button>
      </div>

      {asTable ? (
        <Table label="Sessões por semana">
          <THead>
            <Tr>
              <Th>Semana de</Th>
              <Th className="text-right">Realizadas</Th>
              <Th className="text-right">Agendadas</Th>
            </Tr>
          </THead>
          <TBody>
            {weeks.map((w) => (
              <Tr key={w.weekStart}>
                <Td>{dayMonth(w.weekStart)}</Td>
                <Td className="text-right tabular-nums">{w.completed}</Td>
                <Td className="text-right tabular-nums">{w.scheduled}</Td>
              </Tr>
            ))}
          </TBody>
        </Table>
      ) : (
        <div className="relative">
          <div
            role="img"
            aria-label={`Sessões por semana, de ${dayMonth(weeks[0]!.weekStart)} a ${dayMonth(weeks.at(-1)!.weekStart)}`}
            className="relative flex h-48 items-end gap-3 border-b border-stone-200"
          >
            {showAverage && (
              <div
                aria-hidden
                className="pointer-events-none absolute inset-x-0 z-0 border-t-2 border-dashed border-red-700/70"
                style={{ bottom: `${(average / max) * 100}%` }}
              >
              </div>
            )}
            {weeks.map((w, i) => {
              const total = w.completed + w.scheduled;
              return (
                <div
                  key={w.weekStart}
                  tabIndex={0}
                  onMouseEnter={() => setActive(i)}
                  onMouseLeave={() => setActive(null)}
                  onFocus={() => setActive(i)}
                  onBlur={() => setActive(null)}
                  aria-label={`Semana de ${dayMonth(w.weekStart)}: ${w.completed} realizadas e ${w.scheduled} agendadas`}
                  className="group relative z-10 flex h-full flex-1 items-end justify-center rounded-t-2xl outline-none focus-visible:bg-brand-50 hover:bg-stone-50/70"
                >
                  <div className="flex w-full max-w-12 flex-col justify-end overflow-hidden rounded-t-2xl" style={{ height: `${(total / max) * 100}%` }}>
                    {w.scheduled > 0 && (
                      <div className="w-full" style={{ background: SCHEDULED, height: `${(w.scheduled / total) * 100}%` }} />
                    )}
                    {w.completed > 0 && (
                      <div className="w-full" style={{ background: COMPLETED, height: `${(w.completed / total) * 100}%` }} />
                    )}
                  </div>
                  {active === i && (
                    <div
                      role="tooltip"
                      className="pointer-events-none absolute -top-1 left-1/2 z-30 w-36 -translate-x-1/2 -translate-y-full rounded-xl bg-stone-900 px-3 py-2 text-xs text-white shadow-lg"
                    >
                      <p className="font-semibold">Semana de {dayMonth(w.weekStart)}</p>
                      <p>{w.completed} realizadas</p>
                      <p>{w.scheduled} agendadas</p>
                    </div>
                  )}
                </div>
              );
            })}
          </div>
          <div className="mt-2 flex gap-3" aria-hidden>
            {weeks.map((w) => (
              <span
                key={w.weekStart}
                className={cn(
                  'flex-1 text-center text-xs tabular-nums',
                  w.weekStart === currentWeekStart ? 'font-semibold text-brand-800' : 'text-stone-500',
                )}
              >
                {w.weekStart.slice(8)}/{w.weekStart.slice(5, 7)}
              </span>
            ))}
          </div>
          {empty && (
            <p className="absolute inset-x-0 top-12 text-center text-sm text-stone-500">
              Suas sessões vão aparecer aqui.
            </p>
          )}
        </div>
      )}
    </div>
  );
}
