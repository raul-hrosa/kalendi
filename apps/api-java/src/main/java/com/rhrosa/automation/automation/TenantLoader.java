package com.rhrosa.automation.automation;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.rhrosa.automation.appointments.AgendaRules;
import com.rhrosa.automation.engine.BotMessages;
import com.rhrosa.automation.engine.ModuleKey;
import com.rhrosa.automation.engine.TenantInfo;
import com.rhrosa.automation.engine.Vocabulary;
import com.rhrosa.automation.tenant.BusinessHoursJson;
import com.rhrosa.automation.tenant.BusinessTemplates;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantModule;
import com.rhrosa.automation.tenant.TenantModuleRepository;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.tenant.TenantSettings;
import com.rhrosa.automation.tenant.TenantSettingsRepository;

/** Monta o que o motor sabe da empresa. */
@Component
public class TenantLoader {

	private final TenantRepository tenants;
	private final TenantSettingsRepository settings;
	private final TenantModuleRepository modules;
	private final AgendaRules agenda;

	TenantLoader(TenantRepository tenants, TenantSettingsRepository settings, TenantModuleRepository modules,
			AgendaRules agenda) {
		this.tenants = tenants;
		this.settings = settings;
		this.modules = modules;
		this.agenda = agenda;
	}

	public LoadedTenant load(UUID tenantId) {
		Tenant tenant = tenants.findById(tenantId).orElseThrow();
		TenantSettings s = settings.findById(tenantId).orElseThrow();
		List<ModuleKey> enabled = modules.findEnabled(tenantId).stream().map(TenantModule::getModuleKey)
				.map(TenantLoader::moduleOrNull).filter(m -> m != null).toList();
		TenantInfo info = new TenantInfo(tenant.getName(), ZoneId.of(tenant.getTimezone()), vocabulary(tenant, s),
				BotMessages.fromStored(s.getMessages()), BusinessHoursJson.fromStored(s.getBusinessHours()), enabled);
		return new LoadedTenant(info, agenda.forBot(tenantId), s.getInactivityTimeoutMinutes());
	}

	/** O vocabulário da empresa, ou o do ramo quando o gravado está incompleto. */
	private static Vocabulary vocabulary(Tenant tenant, TenantSettings s) {
		Map<String, String> v = s.getVocabulary();
		if (v != null && v.size() == 4 && v.get("customer") != null && v.get("service") != null
				&& v.get("services") != null && v.get("appointment") != null) {
			return new Vocabulary(v.get("customer"), v.get("service"), v.get("services"), v.get("appointment"));
		}
		return BusinessTemplates.of(tenant.getBusinessType()).vocabulary();
	}

	/** Módulo gravado que o motor não conhece é ignorado (não derruba o bot). */
	private static ModuleKey moduleOrNull(String key) {
		try {
			return ModuleKey.ofKey(key);
		}
		catch (IllegalArgumentException e) {
			return null;
		}
	}
}
