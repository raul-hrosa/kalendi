import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import localFont from 'next/font/local';
import { ToastProvider } from '@/components/ui/toast';
import './globals.css';

/** Outfit (OFL), servida do próprio site: o build não depende de rede. */
const outfit = localFont({
  src: './fonts/outfit-latin.woff2',
  weight: '100 900',
  variable: '--font-outfit',
  display: 'swap',
});

export const metadata: Metadata = {
  title: 'RHROSA Automation',
  description: 'Atendimento automatizado para pequenos negócios',
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="pt-BR" className={outfit.variable}>
      <body className="min-h-dvh font-sans">
        <ToastProvider>{children}</ToastProvider>
      </body>
    </html>
  );
}
