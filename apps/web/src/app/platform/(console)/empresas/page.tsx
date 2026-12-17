import type { Metadata } from 'next';
import { TenantsListPage } from '@/components/platform/tenants-list';

export const metadata: Metadata = { title: 'Empresas' };

export default function Page() {
  return <TenantsListPage />;
}
