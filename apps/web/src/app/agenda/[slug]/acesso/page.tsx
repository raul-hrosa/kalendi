import type { Metadata } from 'next';
import { PatientAccess } from '@/components/public/patient-access';

export const metadata: Metadata = {
  title: 'Entrar na sua agenda',
  robots: { index: false, follow: false },
};

/** Destino do link enviado por e-mail: troca o token por uma sessão e abre a área do paciente. */
export default async function AccessPage(props: PageProps<'/agenda/[slug]/acesso'>) {
  const { slug } = await props.params;
  const { token } = await props.searchParams;
  return <PatientAccess slug={slug} token={typeof token === 'string' ? token : ''} />;
}
