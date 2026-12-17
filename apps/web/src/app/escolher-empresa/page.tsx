import type { Metadata } from 'next';
import { AuthLayout } from '@/components/auth/auth-layout';
import { TenantChooser } from '@/components/auth/tenant-chooser';

export const metadata: Metadata = {
  title: 'Escolha a empresa | Visão Psi',
  robots: { index: false, follow: false },
};

export default function ChooseTenantPage() {
  return (
    <AuthLayout>
      <TenantChooser />
    </AuthLayout>
  );
}
