package com.rhrosa.automation.billing;

/** Sem chave do provedor configurada: o painel funciona, mas o pagamento não. */
public class UnconfiguredBillingGateway implements BillingGateway {

	@Override
	public Created createSubscription(NewSubscription input) {
		throw BillingUnavailable.exception();
	}

	@Override
	public void cancel(String subscriptionId) {
		throw BillingUnavailable.exception();
	}

	@Override
	public void updateValue(String subscriptionId, int priceCents) {
		throw BillingUnavailable.exception();
	}
}
