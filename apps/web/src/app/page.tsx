import Link from 'next/link';
import { getApiHealth } from '@/lib/api';

export const dynamic = 'force-dynamic';

export default async function Home() {
  const api = await getApiHealth();
  return (
    <main className="mx-auto flex max-w-2xl flex-col gap-6 px-6 py-16">
      <header className="flex flex-col gap-2">
        <h1 className="text-3xl font-semibold tracking-tight">Visão Psi</h1>
        <p className="text-stone-600">
          Agenda online para psicólogas e psicólogos. Ambiente de desenvolvimento.
        </p>
      </header>
      <section className="rounded-lg border border-stone-200 bg-white p-4">
        <p className="text-sm text-stone-500">Status da API</p>
        <p className={api === 'ok' ? 'font-medium text-brand-700' : 'font-medium text-red-700'}>
          {api}
        </p>
      </section>
      <Link
        href="/login"
        className="self-start rounded-lg bg-brand-700 px-4 py-2 font-medium text-white hover:bg-brand-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-700"
      >
        Entrar no painel
      </Link>
    </main>
  );
}
