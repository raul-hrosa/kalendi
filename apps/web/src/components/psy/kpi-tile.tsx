import type { ReactNode } from 'react';
import { cn } from '@/components/ui/cn';

type Tint = 'lavender' | 'sky' | 'mint' | 'amber';

const TINTS: Record<Tint, { box: string; label: string }> = {
  lavender: { box: 'bg-brand-100', label: 'text-brand-800' },
  sky: { box: 'bg-sky-100', label: 'text-sky-900' },
  mint: { box: 'bg-emerald-100', label: 'text-emerald-900' },
  amber: { box: 'bg-amber-100', label: 'text-amber-900' },
};

/** Indicador do painel: ícone num círculo branco, rótulo, valor grande e uma linha de contexto. */
export function KpiTile({
  label,
  value,
  hint,
  tone = 'neutral',
  tint = 'lavender',
  icon,
}: {
  label: string;
  value: ReactNode;
  hint?: ReactNode;
  tone?: 'neutral' | 'good' | 'bad';
  tint?: Tint;
  icon?: ReactNode;
}) {
  const t = TINTS[tint];
  return (
    <div className={cn('flex items-start gap-4 rounded-3xl p-5', t.box)}>
      {icon && (
        <span
          aria-hidden="true"
          className={cn(
            'flex size-12 shrink-0 items-center justify-center rounded-full bg-white',
            t.label,
          )}
        >
          {icon}
        </span>
      )}
      <div className="min-w-0">
        <p className={cn('text-sm font-medium', t.label)}>{label}</p>
        <p className="mt-0.5 text-3xl leading-tight font-semibold tracking-tight text-stone-900 tabular-nums">
          {value}
        </p>
        {hint && (
          <p
            className={cn(
              'mt-0.5 text-[13px]',
              tone === 'good' && 'text-emerald-800',
              tone === 'bad' && 'text-red-800',
              tone === 'neutral' && 'text-stone-700',
            )}
          >
            {hint}
          </p>
        )}
      </div>
    </div>
  );
}
