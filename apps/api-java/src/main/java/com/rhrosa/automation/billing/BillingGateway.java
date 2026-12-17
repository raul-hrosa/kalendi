package com.rhrosa.automation.billing;

import java.util.UUID;

/** Porta do provedor de cobrança recorrente (hoje o Asaas). */
public interface BillingGateway {

	record NewSubscription(String name, String email, PlanKey planKey, UUID tenantId) {
	}

	/** {@code checkoutUrl} é a página onde a pessoa escolhe Pix, boleto ou cartão. */
	record Created(String customerId, String subscriptionId, String checkoutUrl) {
	}

	Created createSubscription(NewSubscription input);

	void cancel(String subscriptionId);
}
