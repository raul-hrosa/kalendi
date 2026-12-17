import type { Metadata, Viewport } from 'next';
import type { ReactNode } from 'react';

export const metadata: Metadata = {
  title: { default: 'Console RHROSA', template: '%s | Console RHROSA' },
  robots: { index: false, follow: false },
};

export const viewport: Viewport = { themeColor: '#0f172a' };

/** Console de operação da RHROSA (spec 8.3 e 16): identidade própria, separada do painel das psicólogas. */
export default function PlatformLayout({ children }: { children: ReactNode }) {
  return children;
}
