import type { Metadata, Viewport } from 'next';
import type { ReactNode } from 'react';

export const metadata: Metadata = {
  title: { default: 'Console Visão Psi', template: '%s | Console Visão Psi' },
  robots: { index: false, follow: false },
};

export const viewport: Viewport = { themeColor: '#064632' };

/** Console de operação da Visão Psi (spec 8.3 e 16): identidade própria, separada do painel das psicólogas. */
export default function PlatformLayout({ children }: { children: ReactNode }) {
  return children;
}
