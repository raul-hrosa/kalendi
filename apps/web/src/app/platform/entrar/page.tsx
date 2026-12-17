import type { Metadata } from 'next';
import { PlatformLogin } from '@/components/platform/platform-login';

export const metadata: Metadata = { title: 'Entrar' };

export default function PlatformLoginPage() {
  return <PlatformLogin />;
}
