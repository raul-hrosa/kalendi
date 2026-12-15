import type { TenantTx } from '../../database/types.js';

/** Quanto tempo um pedido do link público espera resposta antes de expirar. */
export const PENDING_TTL_MS = 48 * 60 * 60_000;

/**
 * Expira os pedidos pendentes sem resposta (passadas 48 horas, ou quando o horário pedido já começou:
 * não se confirma sessão no passado). Não há tarefa em segundo plano: quem lê a agenda
 * (lista, visão geral, link público) chama isto antes. Devolve quantos pedidos expiraram.
 */
export async function expirePending(tx: TenantTx, now: Date): Promise<number> {
  const { count } = await tx.appointment.updateMany({
    where: {
      status: 'PENDING',
      OR: [{ createdAt: { lt: new Date(now.getTime() - PENDING_TTL_MS) } }, { scheduledAt: { lte: now } }],
    },
    data: { status: 'EXPIRED' },
  });
  return count;
}
