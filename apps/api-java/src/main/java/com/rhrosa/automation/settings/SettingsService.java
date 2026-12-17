package com.rhrosa.automation.settings;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.JsonFields;
import com.rhrosa.automation.engine.BusinessHours;
import com.rhrosa.automation.tenant.BusinessHoursJson;
import com.rhrosa.automation.tenant.BusinessTemplates;
import com.rhrosa.automation.tenant.PaymentRule;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.tenant.TenantSettings;
import com.rhrosa.automation.tenant.TenantSettingsRepository;

import tools.jackson.databind.JsonNode;

/** Configurações da empresa (spec 7.7): Tenant + TenantSettings. */
@Service
public class SettingsService {

	/** O que o painel da psicóloga ajusta: o nome, a agenda, o pagamento padrão e o link público. */
	private static final Set<String> FIELDS = Set.of("name", "businessHours", "slotIntervalMinutes", "minLeadMinutes",
			"bookingHorizonDays", "defaultPaymentRule", "publicBookingEnabled");

	private final TenantRepository tenants;
	private final TenantSettingsRepository settings;
	private final AuditService audit;

	SettingsService(TenantRepository tenants, TenantSettingsRepository settings, AuditService audit) {
		this.tenants = tenants;
		this.settings = settings;
		this.audit = audit;
	}

	@Transactional(readOnly = true)
	public SettingsView get() {
		return view(TenantContext.required());
	}

	@Transactional
	public SettingsView update(AuthInfo auth, JsonNode body, String ip) {
		return apply(TenantContext.required(), body, auth.userId(), ip);
	}

	private SettingsView apply(UUID tenantId, JsonNode body, UUID actorUserId, String ip) {
		FieldErrors errors = new FieldErrors();
		if (!body.isObject() || body.isEmpty()) {
			throw errors.add("", "Informe ao menos um campo").throwNow();
		}
		body.propertyNames().forEach(key -> {
			if (!FIELDS.contains(key)) {
				errors.add("", "Chave não reconhecida: " + key);
			}
		});
		JsonFields in = new JsonFields(body, errors);
		Tenant tenant = tenants.findById(tenantId).orElseThrow();
		TenantSettings s = settings.findById(tenantId).orElseThrow();

		if (in.has("name")) {
			String name = in.text("name", 2, 80, "Use pelo menos 2 caracteres");
			if (name != null) {
				tenant.rename(name);
			}
		}
		if (in.has("businessHours")) {
			BusinessHours hours = BusinessHoursJson.parse(in.get("businessHours"), "businessHours", errors);
			if (hours != null) {
				s.setBusinessHours(BusinessHoursJson.toStored(hours));
			}
		}
		Integer slot = in.has("slotIntervalMinutes") ? in.integer("slotIntervalMinutes", 5, 240, "Use de 5 a 240") : null;
		Integer lead = in.has("minLeadMinutes") ? in.integer("minLeadMinutes", 0, 10_080, "Use de 0 a 10080") : null;
		Integer horizon = in.has("bookingHorizonDays") ? in.integer("bookingHorizonDays", 1, 90, "Use de 1 a 90") : null;
		if (in.has("defaultPaymentRule")) {
			String rule = in.get("defaultPaymentRule").isString() ? in.get("defaultPaymentRule").asString() : "";
			try {
				s.setDefaultPaymentRule(PaymentRule.valueOf(rule));
			} catch (IllegalArgumentException e) {
				errors.add("defaultPaymentRule", "Valor inválido");
			}
		}
		if (in.has("publicBookingEnabled")) {
			Boolean on = in.bool("publicBookingEnabled");
			if (on != null) {
				s.setPublicBookingEnabled(on);
			}
		}
		errors.throwIfAny();
		if (slot != null) {
			s.setSlotIntervalMinutes(slot);
		}
		if (lead != null) {
			s.setMinLeadMinutes(lead);
		}
		if (horizon != null) {
			s.setBookingHorizonDays(horizon);
		}
		settings.saveAndFlush(s);
		tenants.saveAndFlush(tenant);

		Map<String, Object> metadata = new LinkedHashMap<>();
		List<String> fields = new ArrayList<>();
		body.propertyNames().forEach(fields::add);
		metadata.put("fields", fields);
		audit.record(AuditEntry.of("settings.updated", actorUserId, tenantId, ip).withMetadata(metadata));
		return view(tenantId);
	}

	private SettingsView view(UUID tenantId) {
		Tenant tenant = tenants.findById(tenantId).orElseThrow();
		TenantSettings s = settings.findById(tenantId).orElseThrow();
		Instant updated = s.getUpdatedAt().isAfter(tenant.getUpdatedAt()) ? s.getUpdatedAt() : tenant.getUpdatedAt();
		return new SettingsView(
				new SettingsView.TenantInfo(tenant.getId(), tenant.getName(), tenant.getSlug(), tenant.getBusinessType(),
						tenant.getTimezone(), tenant.getStatus()),
				s.getBusinessHours(), s.getSlotIntervalMinutes(), s.getMinLeadMinutes(), s.getBookingHorizonDays(),
				s.getDefaultPaymentRule(), s.isPublicBookingEnabled(), Iso.format(updated));
	}
}
