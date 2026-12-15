import type { ReactNode } from 'react';
import { cn } from '@/components/ui/cn';

/** Indicador do painel: rótulo, valor grande e uma linha de contexto. */
export function KpiTile({
  label,
  value,
  hint,
  tone = 'neutral',
}: {
  label: string;
  value: ReactNode;
  hint?: ReactNode;
  tone?: 'neutral' | 'good' | 'bad';
}) {
  return (
    <div className="rounded-xl border border-stone-200 bg-white p-4 shadow-xs">
      <p className="text-xs font-medium tracking-wide text-stone-500 uppercase">{label}</p>
      <p className="mt-1.5 text-3xl font-semibold tracking-tight text-stone-900 tabular-nums">
        {value}
      </p>
      {hint && (
        <p
          className={cn(
            'mt-1 text-xs',
            tone === 'good' && 'text-emerald-700',
            tone === 'bad' && 'text-red-700',
            tone === 'neutral' && 'text-stone-500',
          )}
        >
          {hint}
        </p>
      )}
    </div>
  );
}
