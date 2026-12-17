import type { ReactNode } from 'react';
import { PlatformShell } from '@/components/platform/shell';

/** Telas do console (exigem sessão de operador). A entrada fica fora deste grupo, em /platform/entrar. */
export default function ConsoleLayout({ children }: { children: ReactNode }) {
  return <PlatformShell>{children}</PlatformShell>;
}
