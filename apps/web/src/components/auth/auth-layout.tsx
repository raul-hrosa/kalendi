import Image from 'next/image';
import type { ReactNode } from 'react';
import { LegalLinks } from '@/components/legal/legal-page';
import { PsyBrand } from '@/components/panel/brand';
import { IconCalendar, IconCheck, IconUsers } from '@/components/ui/icons';

const POINTS = [
  { icon: IconCalendar, text: 'Agenda semanal com atendimentos recorrentes' },
  { icon: IconUsers, text: 'Link para o paciente pedir horário' },
  { icon: IconCheck, text: 'Pagamento de cada sessão sob controle' },
];

/** Moldura das telas de entrada: fundo lavanda, apresentação à esquerda (desktop) e cartão do formulário. */
export function AuthLayout({ children }: { children: ReactNode }) {
  return (
    <div data-theme="psy" className="flex min-h-dvh bg-stone-50">
      <div className="hidden w-[44%] max-w-xl flex-col justify-between p-10 lg:flex">
        <PsyBrand />
        <div className="max-w-sm">
          <p className="text-4xl leading-tight font-semibold tracking-tight text-stone-900">
            Sua agenda de atendimentos, simples e sob o seu controle.
          </p>
          <ul className="mt-8 flex flex-col gap-3">
            {POINTS.map(({ icon: Icon, text }) => (
              <li key={text} className="flex items-center gap-3 text-stone-700">
                <span
                  aria-hidden="true"
                  className="flex size-10 shrink-0 items-center justify-center rounded-full bg-white text-brand-700"
                >
                  <Icon className="size-5" />
                </span>
                {text}
              </li>
            ))}
          </ul>
        </div>
        <Image
          src="/brand/illustrations/consultorio-hero.svg"
          alt=""
          width={720}
          height={460}
          unoptimized
          className="w-full max-w-sm rounded-2xl"
        />
        <p className="text-sm text-stone-600">Feito para psicólogos que atendem sozinhos.</p>
      </div>
      <div className="flex flex-1 flex-col items-center justify-center px-4 py-10">
        <div className="mb-8 lg:hidden">
          <PsyBrand />
        </div>
        <div className="w-full max-w-sm rounded-xl bg-white p-7 shadow-[0_1px_3px_rgb(31_45_40/0.05)] sm:p-8">
          {children}
        </div>
        <LegalLinks className="mt-6 justify-center" />
      </div>
    </div>
  );
}
