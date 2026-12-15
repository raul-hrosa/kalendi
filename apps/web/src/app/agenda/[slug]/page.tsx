import type { Metadata } from 'next';
import { BookingFlow } from '@/components/public/booking-flow';

export const metadata: Metadata = {
  title: 'Agendar uma sessão',
  robots: { index: false, follow: false },
};

/** Link público do psicólogo: o paciente escolhe um horário livre e o pedido fica pendente. */
export default async function PublicAgendaPage(props: PageProps<'/agenda/[slug]'>) {
  const { slug } = await props.params;
  return <BookingFlow slug={slug} />;
}
