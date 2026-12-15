import type { PaymentRule } from '@rhrosa/contracts';

export type PaymentOrigin = 'MANUAL' | 'RULE';

/** Campos de pagamento que a atualização de uma sessão grava. */
export interface PaymentPatch {
  paid: boolean;
  paidAt: Date | null;
  paidVia: PaymentOrigin | null;
}

const UNPAID: PaymentPatch = { paid: false, paidAt: null, paidVia: null };

/**
 * Decide o que muda no pagamento quando uma sessão é atualizada. `undefined` = não mexe.
 *
 * É o único lugar que dá baixa: a baixa manual e a regra do paciente passam por aqui, e um módulo
 * de cobrança automática (Pix, boleto) deve fazer o mesmo com uma origem nova em `PaymentOrigin`.
 * Regras: só sessão realizada conta como paga; "paid" enviado vence a regra; a regra só atua ao
 * passar a "realizada" (desfazer um pagamento não o refaz sozinho).
 */
export function paymentChange(input: {
  currentStatus: string;
  currentPaid: boolean;
  nextStatus: string;
  requestedPaid: boolean | undefined;
  /** Regra em vigor do paciente (própria ou padrão da empresa). */
  rule: PaymentRule;
  now: Date;
}): PaymentPatch | undefined {
  if (input.nextStatus !== 'COMPLETED') return UNPAID;
  if (input.requestedPaid === false) return UNPAID;
  if (input.requestedPaid === true) {
    return input.currentPaid ? undefined : { paid: true, paidAt: input.now, paidVia: 'MANUAL' };
  }
  const becomesCompleted = input.currentStatus !== 'COMPLETED';
  if (becomesCompleted && input.rule === 'PAY_AT_SESSION') {
    return { paid: true, paidAt: input.now, paidVia: 'RULE' };
  }
  return undefined;
}
