package com.rhrosa.automation.billing;

import com.rhrosa.automation.usage.PlanKind;

/** Planos do psicólogo (os mesmos de PSYCHOLOGIST_PLANS em packages/contracts). O básico não inclui mensagens. */
public enum PlanKey {

	BASIC("Básico", 1990, PlanKind.ESSENTIAL, 0),
	COMPLETE("Completo", 4990, PlanKind.PROFESSIONAL, 300);

	private final String label;
	private final int monthlyPriceCents;
	private final PlanKind planKind;
	private final int includedMessages;

	PlanKey(String label, int monthlyPriceCents, PlanKind planKind, int includedMessages) {
		this.label = label;
		this.monthlyPriceCents = monthlyPriceCents;
		this.planKind = planKind;
		this.includedMessages = includedMessages;
	}

	public String label() { return label; }
	public int monthlyPriceCents() { return monthlyPriceCents; }
	/** Valor gravado em {@code tenant_plans.plan}. */
	public PlanKind planKind() { return planKind; }
	/** Franquia de mensagens de WhatsApp. */
	public int includedMessages() { return includedMessages; }
}
