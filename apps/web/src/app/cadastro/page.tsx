import type { Metadata } from 'next';
import { AuthLayout } from '@/components/auth/auth-layout';
import { SignupEntry } from '@/components/psy/signup-entry';

export const metadata: Metadata = {
  title: 'Criar conta | Agenda para psicólogos',
  robots: { index: false, follow: false },
};

export default function CadastroPage() {
  return (
    <AuthLayout>
      <SignupEntry />
    </AuthLayout>
  );
}
