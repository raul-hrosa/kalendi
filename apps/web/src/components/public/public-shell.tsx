import type { ReactNode } from 'react';
import { initials } from '@/lib/format';

/**
 * Moldura das páginas do paciente: tema do psicólogo, cartão de apresentação no topo e
 * conteúdo logo abaixo. Boa no celular (uma coluna) e no computador (larga).
 */
export function PublicShell({
  title,
  subtitle,
  name,
  note,
  wide,
  children,
}: {
  title: string;
  subtitle?: string;
  /** Nome do consultório: vira o avatar com iniciais. */
  name?: string;
  /** Aviso curto ao lado do título (por exemplo, sobre privacidade). */
  note?: string;
  wide?: boolean;
  children: ReactNode;
}) {
  return (
    <div data-theme="psy" className="min-h-dvh bg-stone-50">
      <main className={wide ? 'mx-auto w-full max-w-5xl px-4 py-8 sm:py-12' : 'mx-auto w-full max-w-xl px-4 py-8 sm:py-12'}>
        <header className="mb-5 flex flex-wrap items-center gap-4 rounded-[28px] bg-white p-5 shadow-[0_1px_3px_rgb(30_33_64/0.05)] sm:p-7">
          {name && (
            <span
              aria-hidden="true"
              className="flex size-16 shrink-0 items-center justify-center rounded-full bg-brand-100 text-xl font-semibold text-brand-800"
            >
              {initials(name)}
            </span>
          )}
          <div className="min-w-0 flex-1 basis-64">
            <h1 className="text-2xl font-semibold tracking-tight text-stone-900 sm:text-[28px]">{title}</h1>
            {subtitle && <p className="mt-1 text-stone-600">{subtitle}</p>}
          </div>
          {note && (
            <p className="basis-64 rounded-2xl bg-emerald-100 px-4 py-3 text-sm text-emerald-900 sm:max-w-xs">
              {note}
            </p>
          )}
        </header>
        {children}
      </main>
    </div>
  );
}
