package com.rhrosa.automation.billing;

/** Estado da assinatura para o painel; {@code readOnly} liga a faixa de pagamento pendente. */
public record BillingView(SubscriptionStatus status, PlanKey planKey, String trialEndsAt, int daysLeft,
		String currentPeriodEnd, String courtesyUntil, boolean readOnly) {
}
