package com.rhrosa.automation.billing;

import java.util.List;

/** Plano que a psicóloga pode contratar hoje, com os complementos que ele aceita. */
public record AvailablePlan(String key, String name, String description, int monthlyPriceCents,
		List<AvailableAddon> addons) {

	public record AvailableAddon(String key, String name, String description, int monthlyPriceCents) {
	}
}
