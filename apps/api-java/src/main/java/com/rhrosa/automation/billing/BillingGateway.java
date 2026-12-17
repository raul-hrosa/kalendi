package com.rhrosa.automation.billing;

import java.util.UUID;

/** Porta do provedor de cobrança recorrente (hoje o Asaas). */
public interface BillingGateway {

	/** {@code planName} e {@code priceCents} já vêm do catálogo: o provedor não conhece os planos. */
	record NewSubscription(String name, String email, String planName, int priceCents, UUID tenantId) {
	}

	/** {@code checkoutUrl} é a página onde a pessoa escolhe Pix, boleto ou cartão. */
	record Created(String customerId, String subscriptionId, String checkoutUrl) {
	}

	Created createSubscription(NewSubscription input);

	void cancel(String subscriptionId);

	/** Novo valor mensal: vale só para as próximas cobranças, as já geradas não mudam. */
	void updateValue(String subscriptionId, int priceCents);
}
