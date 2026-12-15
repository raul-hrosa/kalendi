import type { ReactNode } from 'react';
import { BrandMark } from '@/components/panel/brand';

/** Moldura das telas de entrada: marca à esquerda (desktop) e cartão do formulário. */
export function AuthLayout({ children }: { children: ReactNode }) {
  return (
    <div data-theme="psy" className="flex min-h-dvh">
      <div className="relative hidden w-[44%] max-w-xl flex-col justify-between overflow-hidden bg-brand-900 p-10 text-white lg:flex">
        <BrandMark inverted />
        <div className="relative z-10 max-w-sm">
          <p className="text-3xl leading-tight font-semibold tracking-tight">
            Sua agenda de atendimentos, simples e sob o seu controle.
          </p>
          <p className="mt-4 text-brand-200">
            Pacientes, sessões semanais e pagamentos num só lugar, com um link para o paciente pedir horário.
          </p>
        </div>
        <p className="relative z-10 text-sm text-brand-200">RHROSA Automation</p>
        <svg
          aria-hidden="true"
          viewBox="0 0 400 400"
          className="absolute -right-24 -bottom-24 size-[28rem] text-brand-700/60"
        >
          <circle cx="200" cy="200" r="190" fill="none" stroke="currentColor" strokeWidth="2" />
          <circle cx="200" cy="200" r="140" fill="none" stroke="currentColor" strokeWidth="2" />
          <circle cx="200" cy="200" r="90" fill="none" stroke="currentColor" strokeWidth="2" />
        </svg>
      </div>
      <div className="flex flex-1 flex-col items-center justify-center px-4 py-10">
        <div className="mb-8 lg:hidden">
          <BrandMark />
        </div>
        <div className="w-full max-w-sm">{children}</div>
      </div>
    </div>
  );
}
