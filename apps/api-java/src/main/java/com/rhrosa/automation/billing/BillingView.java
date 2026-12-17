package com.rhrosa.automation.billing;

import java.util.List;

/** Estado da assinatura para o painel; {@code readOnly} liga a faixa de pagamento pendente. */
public record BillingView(SubscriptionStatus status, String planKey, String trialEndsAt, int daysLeft,
		String currentPeriodEnd, String courtesyUntil, boolean readOnly, List<Item> items, int monthlyTotalCents,
		List<Feature> features) {

	/** Plano ou complemento contratado; {@code endsAt} preenchido quer dizer saída agendada. */
	public record Item(ItemKind kind, String key, String name, int priceCents, String startsAt, String endsAt) {
	}

	/** Recurso liberado agora; {@code quota} nula quando só liga ou desliga. */
	public record Feature(String key, Integer quota) {
	}
}
