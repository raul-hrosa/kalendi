package com.rhrosa.automation.contacts;

import java.util.UUID;

import com.rhrosa.automation.tenant.PaymentRule;

/** Um contato na lista, com o resumo das sessões. */
public record ContactListItem(UUID id, String name, String phone, String email, PaymentRule paymentRule,
		String createdAt, String updatedAt, long conversationCount, long appointmentCount, String nextSessionAt,
		long completedCount, Receivable receivable, String seriesLabel) {

	/** Sessões realizadas ainda não pagas, em centavos (preço do serviço). */
	public record Receivable(long cents, long count) {

		static final Receivable NONE = new Receivable(0, 0);
	}

	static ContactListItem of(ContactView c, long conversations, long appointments, String nextSessionAt,
			long completed, Receivable receivable, String seriesLabel) {
		return new ContactListItem(c.id(), c.name(), c.phone(), c.email(), c.paymentRule(), c.createdAt(),
				c.updatedAt(), conversations, appointments, nextSessionAt, completed, receivable, seriesLabel);
	}
}
