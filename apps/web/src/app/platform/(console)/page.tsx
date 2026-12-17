import type { Metadata } from 'next';
import { PlatformOverviewPage } from '@/components/platform/overview';

export const metadata: Metadata = { title: 'Visão geral' };

export default function Page() {
  return <PlatformOverviewPage />;
}
