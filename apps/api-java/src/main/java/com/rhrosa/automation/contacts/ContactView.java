package com.rhrosa.automation.contacts;

import java.math.BigDecimal;
import java.util.UUID;

import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.tenant.PaymentRule;

/** Contato como a API o devolve. {@code paymentRule} sobrepõe a regra da empresa; nulo = usar o padrão. */
public record ContactView(UUID id, String name, String phone, String email, PaymentRule paymentRule, BigDecimal sessionPrice,
		String createdAt, String updatedAt) {

	public static ContactView of(Contact c) {
		return new ContactView(c.getId(), c.getName(), c.getPhone(), c.getEmail(), c.getPaymentRule(),
				c.getSessionPrice(), Iso.format(c.getCreatedAt()), Iso.format(c.getUpdatedAt()));
	}
}
