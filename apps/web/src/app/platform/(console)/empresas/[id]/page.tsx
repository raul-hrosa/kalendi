import type { Metadata } from 'next';
import { TenantDetailPage } from '@/components/platform/tenant-detail';
import { isTenantTab } from '@/components/platform/tenant-tab-keys';

export const metadata: Metadata = { title: 'Empresa' };

export default async function Page(props: PageProps<'/platform/empresas/[id]'>) {
  const [{ id }, search] = await Promise.all([props.params, props.searchParams]);
  const tab = isTenantTab(search['aba']) ? search['aba'] : 'resumo';
  return <TenantDetailPage key={id} id={id} initialTab={tab} />;
}
