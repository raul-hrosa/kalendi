'use client';

import { useState } from 'react';
import { cn, focusRing } from '@/components/ui/cn';
import { Input } from '@/components/ui/field';

export const CANCEL_REASONS = ['Feriado', 'Paciente avisou', 'Imprevisto meu'] as const;

/** Motivos prontos para "Não acontecerá", mais um campo livre. Devolve o texto escolhido. */
export function CancelReasons({ onChange }: { onChange: (reason: string) => void }) {
  const [chip, setChip] = useState<string | null>(CANCEL_REASONS[0]);
  const [other, setOther] = useState('');

  const pick = (value: string | null, text: string) => {
    setChip(value);
    onChange(text);
  };

  return (
    <div className="flex flex-col gap-3">
      <div role="radiogroup" aria-label="Motivo" className="flex flex-wrap gap-2">
        {CANCEL_REASONS.map((reason) => (
          <button
            key={reason}
            type="button"
            role="radio"
            aria-checked={chip === reason}
            onClick={() => pick(reason, reason)}
            className={cn(
              'rounded-(--radius-pill) border px-3 py-1.5 text-sm font-medium transition-colors',
              focusRing,
              chip === reason
                ? 'border-brand-600 bg-brand-50 text-brand-800'
                : 'border-stone-300 bg-white text-stone-700 hover:bg-stone-50',
            )}
          >
            {reason}
          </button>
        ))}
        <button
          type="button"
          role="radio"
          aria-checked={chip === null}
          onClick={() => pick(null, other)}
          className={cn(
            'rounded-(--radius-pill) border px-3 py-1.5 text-sm font-medium transition-colors',
            focusRing,
            chip === null
              ? 'border-brand-600 bg-brand-50 text-brand-800'
              : 'border-stone-300 bg-white text-stone-700 hover:bg-stone-50',
          )}
        >
          Outro
        </button>
      </div>
      {chip === null && (
        <Input
          aria-label="Outro motivo"
          placeholder="Descreva em poucas palavras"
          maxLength={500}
          value={other}
          onChange={(e) => {
            setOther(e.target.value);
            onChange(e.target.value);
          }}
        />
      )}
    </div>
  );
}
