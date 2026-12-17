package com.rhrosa.automation.settings;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.JsonFields;
import com.rhrosa.automation.engine.BotMessages;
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

	private static final Set<String> FIELDS = Set.of("name", "businessHours", "slotIntervalMinutes", "minLeadMinutes",
			"bookingHorizonDays", "inactivityTimeoutMinutes", "messages", "defaultPaymentRule", "publicBookingEnabled");
	private static final List<String> MESSAGE_KEYS = List.of("welcome", "handoff", "handback", "invalid",
			"invalidOfferHuman", "expired", "unsupportedMedia", "error");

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
		UUID tenantId = TenantContext.required();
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
		Integer inactivity = in.has("inactivityTimeoutMinutes")
				? in.integer("inactivityTimeoutMinutes", 5, 1_440, "Use de 5 a 1440") : null;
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
		List<String> messageKeys = new ArrayList<>();
		if (in.has("messages")) {
			Map<String, String> merged = mergeMessages(s.getMessages(), in.get("messages"), messageKeys, errors);
			if (merged != null) {
				s.setMessages(merged);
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
		if (inactivity != null) {
			s.setInactivityTimeoutMinutes(inactivity);
		}
		settings.saveAndFlush(s);
		tenants.saveAndFlush(tenant);

		Map<String, Object> metadata = new LinkedHashMap<>();
		List<String> fields = new ArrayList<>();
		body.propertyNames().forEach(fields::add);
		metadata.put("fields", fields);
		if (in.has("messages")) {
			metadata.put("messages", messageKeys);
		}
		audit.record(AuditEntry.of("settings.updated", auth.userId(), tenantId, ip).withMetadata(metadata));
		return view(tenantId);
	}

	private static Map<String, String> mergeMessages(Map<String, String> current, JsonNode node,
			List<String> keys, FieldErrors errors) {
		if (!node.isObject()) {
			errors.add("messages", "Textos inválidos");
			return null;
		}
		Map<String, String> merged = new LinkedHashMap<>(defaults());
		merged.putAll(current);
		boolean ok = true;
		for (String key : node.propertyNames()) {
			if (!MESSAGE_KEYS.contains(key)) {
				continue;
			}
			JsonNode value = node.get(key);
			String text = value.isString() ? value.asString() : "";
			if (text.isEmpty() || text.length() > 500) {
				errors.add("messages." + key, text.isEmpty() ? "Informe o texto" : "Use no máximo 500 caracteres");
				ok = false;
			} else {
				merged.put(key, text);
				keys.add(key);
			}
		}
		return ok ? merged : null;
	}

	private static Map<String, String> defaults() {
		BotMessages d = BotMessages.DEFAULT;
		Map<String, String> m = new LinkedHashMap<>();
		m.put("welcome", d.welcome());
		m.put("handoff", d.handoff());
		m.put("handback", d.handback());
		m.put("invalid", d.invalid());
		m.put("invalidOfferHuman", d.invalidOfferHuman());
		m.put("expired", d.expired());
		m.put("unsupportedMedia", d.unsupportedMedia());
		m.put("error", d.error());
		return m;
	}

	private SettingsView view(UUID tenantId) {
		Tenant tenant = tenants.findById(tenantId).orElseThrow();
		TenantSettings s = settings.findById(tenantId).orElseThrow();
		Map<String, String> messages = new LinkedHashMap<>(defaults());
		messages.putAll(s.getMessages());
		Map<String, String> vocabulary = s.getVocabulary().size() == 4 ? s.getVocabulary() : templateVocabulary(tenant);
		Instant updated = s.getUpdatedAt().isAfter(tenant.getUpdatedAt()) ? s.getUpdatedAt() : tenant.getUpdatedAt();
		return new SettingsView(
				new SettingsView.TenantInfo(tenant.getId(), tenant.getName(), tenant.getSlug(), tenant.getBusinessType(),
						tenant.getTimezone(), tenant.getStatus()),
				s.getBusinessHours(), s.getSlotIntervalMinutes(), s.getMinLeadMinutes(), s.getBookingHorizonDays(),
				s.getInactivityTimeoutMinutes(), messages, s.getDefaultPaymentRule(), s.isPublicBookingEnabled(),
				vocabulary, s.isSimulatorEnabled(), s.getSimulatorAccessCodeHash() != null, Iso.format(updated));
	}

	private static Map<String, String> templateVocabulary(Tenant tenant) {
		var v = BusinessTemplates.of(tenant.getBusinessType()).vocabulary();
		Map<String, String> m = new LinkedHashMap<>();
		m.put("customer", v.customer());
		m.put("service", v.service());
		m.put("services", v.services());
		m.put("appointment", v.appointment());
		return m;
	}
}
