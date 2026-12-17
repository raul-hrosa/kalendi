import type { Metadata } from 'next';
import { NewTenantWizard } from '@/components/platform/new-tenant-wizard';

export const metadata: Metadata = { title: 'Nova empresa' };

export default function Page() {
  return <NewTenantWizard />;
}
