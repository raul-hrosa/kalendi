import { cn } from '@/components/ui/cn';

/** Marca da RHROSA: símbolo de balão com fluxo e o nome. */
export function BrandMark({ className, inverted }: { className?: string; inverted?: boolean }) {
  return (
    <span className={cn('flex items-center gap-2.5', className)}>
      <svg viewBox="0 0 32 32" className="size-8 shrink-0" aria-hidden="true">
        <rect width="32" height="32" rx="9" fill={inverted ? '#ffffff' : '#115e59'} />
        <path
          d="M9 10.5h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2h-6.5L12 25v-3.5H9a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2Z"
          fill={inverted ? '#115e59' : '#ffffff'}
        />
        <circle cx="12.5" cy="16" r="1.4" fill={inverted ? '#ffffff' : '#34b3a1'} />
        <circle cx="16.5" cy="16" r="1.4" fill={inverted ? '#ffffff' : '#34b3a1'} />
        <circle cx="20.5" cy="16" r="1.4" fill={inverted ? '#ffffff' : '#34b3a1'} />
      </svg>
      <span className="leading-tight">
        <span className="block text-[15px] font-bold tracking-tight">RHROSA</span>
        <span
          className={cn(
            'block text-[11px] font-medium tracking-wide uppercase',
            inverted ? 'text-brand-200' : 'text-stone-500',
          )}
        >
          Automation
        </span>
      </span>
    </span>
  );
}

/** Nome provisório do produto do psicólogo: troque aqui e vale em todo o painel. */
export const PSY_PRODUCT_NAME = 'Agenda Psi';

/** Marca do painel do psicólogo: quadrado índigo com o Ψ e o nome do produto. */
export function PsyBrand({ className }: { className?: string }) {
  return (
    <span className={cn('flex items-center gap-2.5', className)}>
      <span
        aria-hidden="true"
        className="flex size-10 shrink-0 items-center justify-center rounded-2xl bg-brand-600 text-xl font-semibold text-white"
      >
        Ψ
      </span>
      <span className="text-lg font-semibold tracking-tight text-stone-900">{PSY_PRODUCT_NAME}</span>
    </span>
  );
}
