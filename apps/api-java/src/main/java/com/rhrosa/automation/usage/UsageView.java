package com.rhrosa.automation.usage;

import java.util.List;

/** Consumo do mês (soma dos contadores de todos os canais) e franquia do plano (contrato usageSchema). */
public record UsageView(String period, List<Category> byCategory, Totals totals, Plan plan, long overageMessages,
		long overageCents, Double usedPercent) {

	public record Category(BillableCategory category, long delivered, long free, long estimatedCostCents) {
	}

	public record Totals(long delivered, long free, long estimatedCostCents) {
	}

	public record Plan(PlanKind plan, int includedMessages, int overagePriceCents, int monthlyPriceCents) {
	}
}
