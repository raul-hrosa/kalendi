import type { Metadata } from 'next';
import { PatientSessionsView } from '@/components/public/patient-sessions';

export const metadata: Metadata = {
  title: 'Minhas sessões',
  robots: { index: false, follow: false },
};

/** Área do paciente: só as próximas sessões com este psicólogo, somente leitura. */
export default async function MySessionsPage(props: PageProps<'/agenda/[slug]/minha-agenda'>) {
  const { slug } = await props.params;
  return <PatientSessionsView slug={slug} />;
}
