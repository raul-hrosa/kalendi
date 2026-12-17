package com.rhrosa.automation.settings;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.rhrosa.automation.tenant.PaymentRule;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantSettings;

/** GET /settings. */
public record SettingsView(TenantInfo tenant, Map<String, List<Map<String, String>>> businessHours,
		int slotIntervalMinutes, int minLeadMinutes, int bookingHorizonDays, PaymentRule defaultPaymentRule,
		boolean publicBookingEnabled, String updatedAt) {

	public record TenantInfo(UUID id, String name, String slug, Tenant.BusinessType businessType, String timezone,
			Tenant.Status status) {
	}
}
