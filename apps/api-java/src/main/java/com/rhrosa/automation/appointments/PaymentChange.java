package com.rhrosa.automation.appointments;

import java.time.Instant;
import java.util.Optional;

import com.rhrosa.automation.tenant.PaymentRule;

/**
 * Decide o que muda no pagamento quando uma sessão é atualizada. É o único lugar que dá baixa: a baixa manual e
 * a regra do paciente passam por aqui, e um módulo de cobrança automática (Pix, boleto) deve fazer o mesmo com
 * uma origem nova em {@link PaymentOrigin}.
 *
 * <p>Regras: só sessão realizada conta como paga; "paid" enviado vence a regra; a regra só atua ao passar a
 * "realizada" (desfazer um pagamento não o refaz sozinho).
 */
public final class PaymentChange {

	/** Campos de pagamento que a atualização de uma sessão grava. */
	public record Patch(boolean paid, Instant paidAt, PaymentOrigin paidVia) {
	}

	private static final Patch UNPAID = new Patch(false, null, null);

	private PaymentChange() {
	}

	/** Vazio = não mexe no pagamento. */
	public static Optional<Patch> of(AppointmentStatus currentStatus, boolean currentPaid, AppointmentStatus nextStatus,
			Boolean requestedPaid, PaymentRule rule, Instant now) {
		if (nextStatus != AppointmentStatus.COMPLETED) {
			return Optional.of(UNPAID);
		}
		if (Boolean.FALSE.equals(requestedPaid)) {
			return Optional.of(UNPAID);
		}
		if (Boolean.TRUE.equals(requestedPaid)) {
			return currentPaid ? Optional.empty() : Optional.of(new Patch(true, now, PaymentOrigin.MANUAL));
		}
		boolean becomesCompleted = currentStatus != AppointmentStatus.COMPLETED;
		if (becomesCompleted && rule == PaymentRule.PAY_AT_SESSION) {
			return Optional.of(new Patch(true, now, PaymentOrigin.RULE));
		}
		return Optional.empty();
	}
}
