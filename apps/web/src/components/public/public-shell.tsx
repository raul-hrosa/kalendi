import type { ReactNode } from 'react';

/** Moldura das páginas do paciente: tema do psicólogo, uma coluna, boa no celular. */
export function PublicShell({ title, subtitle, children }: { title: string; subtitle?: string; children: ReactNode }) {
  return (
    <div data-theme="psy" className="min-h-dvh bg-stone-50">
      <main className="mx-auto w-full max-w-xl px-4 py-8 sm:py-12">
        <header className="mb-6">
          <h1 className="text-2xl font-semibold tracking-tight text-stone-900">{title}</h1>
          {subtitle && <p className="mt-1 text-sm text-stone-600">{subtitle}</p>}
        </header>
        {children}
      </main>
    </div>
  );
}
