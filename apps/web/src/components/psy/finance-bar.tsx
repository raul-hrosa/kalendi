import type { Overview } from '@rhrosa/contracts';
import { formatCents } from './money';

/** Passos do mesmo azul, do mais escuro (recebido) ao mais claro (previsto). */
const SEGMENTS = [
  { key: 'receivedCents', label: 'Recebido', color: '#2f7360' },
  { key: 'receivableCents', label: 'A receber', color: '#6fa996' },
  { key: 'forecastCents', label: 'Previsto', color: '#9cc7b8' },
] as const;

/** Financeiro do mês: barra segmentada com legenda e valores. */
export function FinanceBar({ finance }: { finance: Overview['finance'] }) {
  const total = SEGMENTS.reduce((sum, s) => sum + finance[s.key], 0);
  return (
    <div>
      <div
        className="flex h-3 w-full gap-0.5 overflow-hidden rounded-(--radius-pill) bg-stone-100"
        role="img"
        aria-label={SEGMENTS.map((s) => `${s.label} ${formatCents(finance[s.key])}`).join(', ')}
      >
        {total > 0 &&
          SEGMENTS.filter((s) => finance[s.key] > 0).map((s) => (
            <div
              key={s.key}
              style={{ background: s.color, width: `${(finance[s.key] / total) * 100}%` }}
            />
          ))}
      </div>
      <dl className="mt-4 grid gap-3 sm:grid-cols-3">
        {SEGMENTS.map((s) => (
          <div key={s.key}>
            <dt className="flex items-center gap-1.5 text-xs text-stone-600">
              <span aria-hidden className="size-2.5 rounded-sm" style={{ background: s.color }} />
              {s.label}
            </dt>
            <dd className="mt-0.5 text-lg font-semibold text-stone-900 tabular-nums">
              {formatCents(finance[s.key])}
            </dd>
          </div>
        ))}
      </dl>
    </div>
  );
}
