import type { Metadata } from 'next';
import { InviteAccept } from '@/components/platform/invite-accept';

export const metadata: Metadata = {
  title: 'Convite | Visão Psi',
  robots: { index: false, follow: false },
  referrer: 'no-referrer',
};

/** Página pública para aceitar convite ou redefinir senha (spec 7.1). */
export default async function Page(props: PageProps<'/convite/[token]'>) {
  const { token } = await props.params;
  return <InviteAccept token={token} />;
}
