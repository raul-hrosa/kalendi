import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import localFont from 'next/font/local';
import { ToastProvider } from '@/components/ui/toast';
import './globals.css';

/** Inter (OFL, a fonte do kit de marca), servida do próprio site: o build não depende de rede. */
const inter = localFont({
  src: './fonts/inter-latin.woff2',
  weight: '100 900',
  variable: '--font-inter',
  display: 'swap',
});

export const metadata: Metadata = {
  title: 'Visão Psi',
  description: 'Agenda online para psicólogas e psicólogos que atendem sozinhos',
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="pt-BR" className={inter.variable}>
      <body className="min-h-dvh font-sans">
        <ToastProvider>{children}</ToastProvider>
      </body>
    </html>
  );
}
