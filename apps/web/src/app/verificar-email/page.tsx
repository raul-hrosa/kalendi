import type { Metadata } from 'next';
import { AuthLayout } from '@/components/auth/auth-layout';
import { VerifyEmail } from '@/components/psy/verify-email';

export const metadata: Metadata = {
  title: 'Confirmar e-mail | Agenda para psicólogos',
  robots: { index: false, follow: false },
  referrer: 'no-referrer',
};

export default async function VerificarEmailPage(props: PageProps<'/verificar-email'>) {
  const { token } = await props.searchParams;
  return (
    <AuthLayout>
      <VerifyEmail token={typeof token === 'string' ? token : null} />
    </AuthLayout>
  );
}
