import type { AppointmentStatus } from '@rhrosa/contracts';
import type { BadgeTone } from '@/components/ui/badge';

/** Nome legível de cada etapa do fluxo (spec 5.2). Etapas novas caem no código. */
const STEP_LABELS: Record<string, string> = {
  MAIN_MENU: 'Menu principal',
  HUMAN_HANDOFF: 'Aguardando atendente',
  CLOSED: 'Encerrada',
  'scheduling.SERVICE_SELECTION': 'Agendamento: escolhendo o serviço',
  'scheduling.DATE_SELECTION': 'Agendamento: escolhendo o dia',
  'scheduling.TIME_SELECTION': 'Agendamento: escolhendo o horário',
  'scheduling.CUSTOMER_NAME': 'Agendamento: informando o nome',
  'scheduling.CONFIRMATION': 'Agendamento: confirmando',
  'scheduling.COMPLETED': 'Agendamento concluído',
  'faq.TOPIC_LIST': 'Dúvidas: vendo os temas',
  'faq.ANSWER': 'Dúvidas: resposta enviada',
  'faq.FREE_TEXT': 'Dúvidas: escrevendo a pergunta',
  'faq.NO_MATCH': 'Dúvidas: sem resposta encontrada',
};

export const stepLabel = (step: string) =>
  STEP_LABELS[step] ?? STEP_LABELS[step.replace(/^core\./, '')] ?? step;

export const EXECUTION_STATUS_LABEL = {
  ACTIVE: 'Em andamento',
  COMPLETED: 'Concluída',
  EXPIRED: 'Expirada',
  CANCELLED: 'Cancelada',
  FAILED: 'Falhou',
} as const;

export const APPOINTMENT_STATUS: Record<AppointmentStatus, { label: string; tone: BadgeTone }> = {
  CONFIRMED: { label: 'Confirmado', tone: 'brand' },
  COMPLETED: { label: 'Realizado', tone: 'success' },
  NO_SHOW: { label: 'Não compareceu', tone: 'warning' },
  CANCELLED: { label: 'Cancelado', tone: 'neutral' },
  PENDING: { label: 'Aguardando', tone: 'warning' },
  DECLINED: { label: 'Recusado', tone: 'neutral' },
  EXPIRED: { label: 'Expirado', tone: 'neutral' },
};

export const SOURCE_LABEL = { BOT: 'Pelo bot', ADMIN: 'Pelo painel', PUBLIC_LINK: 'Pelo link público' } as const;

export const CHANNEL_LABEL = { SIMULATOR: 'Simulador', WHATSAPP_CLOUD: 'WhatsApp' } as const;

export function conversationBadge(c: { status: 'OPEN' | 'CLOSED'; mode: 'BOT' | 'HUMAN' }): {
  label: string;
  tone: BadgeTone;
} {
  if (c.status === 'CLOSED') return { label: 'Encerrada', tone: 'neutral' };
  if (c.mode === 'HUMAN') return { label: 'Aguardando humano', tone: 'warning' };
  return { label: 'Bot', tone: 'brand' };
}
