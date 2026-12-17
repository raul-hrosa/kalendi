import type { ComponentType } from 'react';
import {
  IconCalendar,
  IconClock,
  IconDashboard,
  IconList,
  IconSettings,
  IconTag,
  IconUsers,
  IconWallet,
} from '@/components/ui/icons';

export interface PsyNavItem {
  href: string;
  label: string;
  icon: ComponentType<{ className?: string }>;
}

/** Menu do painel do psicólogo (sem Conversas, simulador nem apresentação). */
export const PSY_NAV: PsyNavItem[] = [
  { href: '/painel', label: 'Visão geral', icon: IconDashboard },
  { href: '/painel/agenda', label: 'Agenda', icon: IconCalendar },
  { href: '/painel/pedidos', label: 'Pedidos', icon: IconClock },
  { href: '/painel/services', label: 'Serviços', icon: IconList },
  { href: '/painel/contacts', label: 'Pacientes', icon: IconUsers },
  { href: '/painel/financeiro', label: 'Financeiro', icon: IconWallet },
  { href: '/painel/assinatura', label: 'Assinatura', icon: IconTag },
  { href: '/painel/settings', label: 'Configurações', icon: IconSettings },
];
