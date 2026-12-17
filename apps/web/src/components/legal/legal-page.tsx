import Link from 'next/link';
import type { ReactNode } from 'react';
import { PsyBrand } from '@/components/panel/brand';
import { LEGAL } from '@/lib/legal';

/** Moldura das páginas de texto legal: marca no topo, leitura em coluna estreita e links entre as duas páginas. */
export function LegalPage({
  title,
  intro,
  children,
}: {
  title: string;
  intro: string;
  children: ReactNode;
}) {
  return (
    <div data-theme="psy" className="min-h-dvh bg-stone-50">
      <header className="mx-auto flex w-full max-w-3xl items-center justify-between px-4 py-6">
        <Link href="/login" aria-label="Ir para o login">
          <PsyBrand />
        </Link>
        <Link
          href="/login"
          className="text-sm font-semibold text-brand-700 underline-offset-2 hover:underline"
        >
          Entrar
        </Link>
      </header>
      <main className="mx-auto w-full max-w-3xl px-4 pb-16">
        <article className="rounded-xl bg-white p-6 shadow-[0_1px_3px_rgb(31_45_40/0.05)] sm:p-10">
          <h1 className="text-3xl font-semibold tracking-tight text-stone-900">{title}</h1>
          <p className="mt-2 text-sm text-stone-500">Última atualização: {LEGAL.updatedAt}</p>
          <p className="mt-6 text-base leading-relaxed text-stone-700">{intro}</p>
          <div className="mt-8 flex flex-col gap-8">{children}</div>
        </article>
        <LegalLinks className="mt-6 justify-center" />
      </main>
    </div>
  );
}

/** Seção numerada do texto. */
export function LegalSection({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-3 text-base leading-relaxed text-stone-700">
      <h2 className="text-xl font-semibold tracking-tight text-stone-900">{title}</h2>
      {children}
    </section>
  );
}

/** Links para as duas páginas; usado no rodapé das telas de entrada e do agendamento público. */
export function LegalLinks({ className }: { className?: string }) {
  return (
    <nav
      aria-label="Documentos legais"
      className={`flex flex-wrap gap-x-4 gap-y-1 text-sm text-stone-600 ${className ?? ''}`}
    >
      <Link href="/privacidade" className="underline-offset-2 hover:underline">
        Política de Privacidade
      </Link>
      <Link href="/termos" className="underline-offset-2 hover:underline">
        Termos de Uso
      </Link>
    </nav>
  );
}
