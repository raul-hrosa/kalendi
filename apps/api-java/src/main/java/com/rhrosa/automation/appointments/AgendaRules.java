package com.rhrosa.automation.appointments;

import java.time.ZoneId;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.rhrosa.automation.engine.Availability;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.tenant.TenantSettings;
import com.rhrosa.automation.tenant.TenantSettingsRepository;
import com.rhrosa.automation.tenant.BusinessHoursJson;

/**
 * Regras da agenda da empresa (expediente, intervalo, horizonte e fuso). {@link #forPanel} é a mesma grade do bot
 * sem antecedência mínima: antecedência e horizonte são regras do atendimento automático, não do painel.
 */
@Component
public class AgendaRules {

	private final TenantRepository tenants;
	private final TenantSettingsRepository settings;

	AgendaRules(TenantRepository tenants, TenantSettingsRepository settings) {
		this.tenants = tenants;
		this.settings = settings;
	}

	public Availability.Rules forBot(UUID tenantId) {
		return load(tenantId, false);
	}

	public Availability.Rules forPanel(UUID tenantId) {
		return load(tenantId, true);
	}

	private Availability.Rules load(UUID tenantId, boolean panel) {
		Tenant tenant = tenants.findById(tenantId).orElseThrow();
		TenantSettings s = settings.findById(tenantId).orElseThrow();
		return new Availability.Rules(BusinessHoursJson.fromStored(s.getBusinessHours()), s.getSlotIntervalMinutes(),
				panel ? 0 : s.getMinLeadMinutes(), s.getBookingHorizonDays(), ZoneId.of(tenant.getTimezone()));
	}
}
