import type { Metadata } from 'next';
import { CatalogPage } from '@/components/platform/catalog-view';

export const metadata: Metadata = { title: 'Planos' };

export default function Page() {
  return <CatalogPage />;
}
