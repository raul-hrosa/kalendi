'use client';

import { DashboardView } from '@/components/dashboard/dashboard-view';
import { usePanel } from '@/components/panel/panel-context';
import { OverviewView } from '@/components/psy/overview-view';

/** Início do painel: psicólogo vê a Visão geral; as demais empresas, o dashboard de módulos. */
export default function DashboardPage() {
  const { tenant } = usePanel();
  return tenant.businessType === 'PSYCHOLOGIST' ? <OverviewView /> : <DashboardView />;
}
