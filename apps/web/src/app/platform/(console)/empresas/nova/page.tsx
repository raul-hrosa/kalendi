import type { Metadata } from 'next';
import { NewTenantWizard } from '@/components/platform/new-tenant-wizard';

export const metadata: Metadata = { title: 'Nova empresa' };

type Params = { [key: string]: string | string[] | undefined };

const one = (v: string | string[] | undefined) =>
  typeof v === 'string' ? v.slice(0, 120) : undefined;

export default async function Page({ searchParams }: { searchParams: Promise<Params> }) {
  // Vem do botão "Criar empresa" de um pedido de parceria; só pré-preenche, nada é enviado sozinho.
  const q = await searchParams;
  return (
    <NewTenantWizard
      initial={{ name: one(q['nome']), adminName: one(q['nome']), adminEmail: one(q['email']) }}
    />
  );
}
