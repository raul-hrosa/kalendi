import type { Metadata } from 'next';
import { PartnersPage } from '@/components/platform/partners-view';

export const metadata: Metadata = { title: 'Parceiros' };

export default function Page() {
  return <PartnersPage />;
}
