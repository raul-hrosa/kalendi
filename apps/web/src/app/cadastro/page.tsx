import type { Metadata } from 'next';
import { AuthLayout } from '@/components/auth/auth-layout';
import { SignupForm } from '@/components/psy/signup-form';

export const metadata: Metadata = {
  title: 'Criar conta | Agenda para psicólogos',
  robots: { index: false, follow: false },
};

export default function CadastroPage() {
  return (
    <AuthLayout>
      <SignupForm />
    </AuthLayout>
  );
}
