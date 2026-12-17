import type { Metadata } from 'next';
import { AuditPage } from '@/components/platform/audit-list';

export const metadata: Metadata = { title: 'Auditoria' };

export default function Page() {
  return <AuditPage />;
}
