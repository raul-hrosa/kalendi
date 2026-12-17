package com.rhrosa.automation.appointments;

import static com.rhrosa.automation.appointments.AppointmentStatus.CANCELLED;
import static com.rhrosa.automation.appointments.AppointmentStatus.COMPLETED;
import static com.rhrosa.automation.appointments.AppointmentStatus.CONFIRMED;
import static com.rhrosa.automation.appointments.AppointmentStatus.NO_SHOW;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.rhrosa.automation.appointments.PaymentChange.Patch;
import com.rhrosa.automation.tenant.PaymentRule;

/** A regra única de baixa: porta de TypeScript (payment-change.ts), caso a caso. */
class PaymentChangeTest {

	private static final Instant NOW = Instant.parse("2026-12-16T12:00:00Z");

	private static Optional<Patch> change(AppointmentStatus from, boolean paid, AppointmentStatus to, Boolean requested,
			PaymentRule rule) {
		return PaymentChange.of(from, paid, to, requested, rule, NOW);
	}

	@Test
	void anythingOtherThanCompletedIsUnpaid() {
		assertThat(change(CONFIRMED, false, NO_SHOW, null, PaymentRule.PAY_AT_SESSION))
				.contains(new Patch(false, null, null));
		assertThat(change(COMPLETED, true, CANCELLED, true, PaymentRule.PAY_LATER))
				.contains(new Patch(false, null, null));
	}

	@Test
	void explicitUnpaidClearsThePayment() {
		assertThat(change(COMPLETED, true, COMPLETED, false, PaymentRule.PAY_AT_SESSION))
				.contains(new Patch(false, null, null));
	}

	@Test
	void explicitPaidIsManualAndOnlyTheFirstTime() {
		assertThat(change(COMPLETED, false, COMPLETED, true, PaymentRule.PAY_LATER))
				.contains(new Patch(true, NOW, PaymentOrigin.MANUAL));
		assertThat(change(COMPLETED, true, COMPLETED, true, PaymentRule.PAY_LATER)).isEmpty();
	}

	@Test
	void explicitPaidBeatsThePatientRule() {
		assertThat(change(CONFIRMED, false, COMPLETED, true, PaymentRule.PAY_AT_SESSION))
				.contains(new Patch(true, NOW, PaymentOrigin.MANUAL));
	}

	@Test
	void theRuleOnlyActsWhenTheSessionBecomesCompleted() {
		assertThat(change(CONFIRMED, false, COMPLETED, null, PaymentRule.PAY_AT_SESSION))
				.contains(new Patch(true, NOW, PaymentOrigin.RULE));
		assertThat(change(CONFIRMED, false, COMPLETED, null, PaymentRule.PAY_LATER)).isEmpty();
		// já realizada e desfeito o pagamento: a regra não refaz sozinha
		assertThat(change(COMPLETED, false, COMPLETED, null, PaymentRule.PAY_AT_SESSION)).isEmpty();
	}
}
