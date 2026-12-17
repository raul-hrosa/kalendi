import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import { PanelProvider } from '@/components/panel/panel-context';
import { PanelShell } from '@/components/panel/panel-shell';

export const metadata: Metadata = {
  title: 'Painel | Visão Psi',
  robots: { index: false, follow: false },
};

/** Painel da empresa (spec 8.1). Sem sessão, o PanelProvider manda para /login. */
export default function PanelLayout({ children }: { children: ReactNode }) {
  return (
    <PanelProvider>
      <PanelShell>{children}</PanelShell>
    </PanelProvider>
  );
}
