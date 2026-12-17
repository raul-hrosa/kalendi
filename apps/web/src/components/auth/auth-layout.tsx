import Image from 'next/image';
import type { ReactNode } from 'react';
import { VisaOpsiLogo } from '@/components/brand/visaopsi-logo';
import { LegalLinks } from '@/components/legal/legal-page';
import { IconCalendar, IconUsers, IconWallet } from '@/components/ui/icons';

const POINTS = [
  {
    icon: IconCalendar,
    title: 'Agenda inteligente',
    text: 'Agendamentos recorrentes e controle de sessões.',
  },
  {
    icon: IconUsers,
    title: 'Gestão de pacientes',
    text: 'Cadastro, histórico e link de agendamento.',
  },
  {
    icon: IconWallet,
    title: 'Financeiro',
    text: 'Controle do recebimento de cada sessão.',
  },
];

/** Painel de apresentação (só no desktop): foto do consultório com a marca, a promessa e os três pilares. */
function Showcase() {
  return (
    <aside className="relative hidden overflow-hidden bg-brand-950 text-white lg:block">
      <Image
        src="/brand/auth-background.jpg"
        alt=""
        fill
        priority
        sizes="50vw"
        className="object-cover object-bottom"
      />
      {/* Escurece o alto da foto, onde fica o texto, e deixa a poltrona e a planta à vista embaixo. */}
      <div
        aria-hidden="true"
        className="absolute inset-0 bg-linear-to-b from-brand-950/80 via-brand-950/60 via-60% to-brand-950/10"
      />
      <div className="relative flex h-full flex-col justify-center px-10 py-10 xl:px-16">
        <div className="mx-auto w-full max-w-lg">
          <VisaOpsiLogo onDark className="h-11 w-fit" />
          <span aria-hidden="true" className="mt-8 block h-1 w-12 rounded-full bg-brand-400" />
          <h1 className="mt-6 max-w-lg text-4xl leading-[1.1] font-bold tracking-tight xl:text-5xl">
            Gestão completa para o seu consultório psicológico
          </h1>
          <p className="mt-5 max-w-md text-lg leading-snug text-white/85">
            Organize sua agenda, atenda seus pacientes e gerencie seu consultório em um só lugar.
          </p>
          <ul className="mt-8 flex max-w-md flex-col gap-3">
            {POINTS.map(({ icon: Icon, title, text }) => (
              <li
                key={title}
                className="flex items-center gap-4 rounded-2xl bg-brand-950/60 p-2.5 pr-4 ring-1 ring-white/10 backdrop-blur-sm"
              >
                <span
                  aria-hidden="true"
                  className="flex size-12 shrink-0 items-center justify-center rounded-xl bg-white/12 text-brand-200 ring-1 ring-white/15"
                >
                  <Icon className="size-6" />
                </span>
                <span>
                  <span className="block font-semibold">{title}</span>
                  <span className="block text-sm text-white/80">{text}</span>
                </span>
              </li>
            ))}
          </ul>
        </div>
      </div>
    </aside>
  );
}

/**
 * Moldura das telas de entrada: no desktop, a foto com a apresentação à esquerda e o cartão do
 * formulário à direita; no celular, só o cartão, com a marca no topo.
 */
export function AuthLayout({ children }: { children: ReactNode }) {
  return (
    <div data-theme="psy" className="grid min-h-dvh bg-brand-50 lg:grid-cols-2">
      <Showcase />
      <main className="flex flex-col items-center justify-center px-4 py-10">
        <VisaOpsiLogo className="mb-8 h-10 lg:hidden" />
        <div className="w-full max-w-md rounded-2xl bg-white p-7 shadow-[0_8px_30px_rgb(20_92_67/0.08)] ring-1 ring-brand-900/5 sm:p-9">
          <VisaOpsiLogo variant="symbol" className="mx-auto mb-5 hidden h-14 lg:block" />
          {children}
        </div>
        <LegalLinks className="mt-6 justify-center" />
      </main>
    </div>
  );
}
