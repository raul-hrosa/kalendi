package com.rhrosa.automation.platform;

import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.web.JsonFields;
import com.rhrosa.automation.common.validation.Normalize;
import com.rhrosa.automation.engine.BotMessages;
import com.rhrosa.automation.tenant.BusinessHoursJson;
import com.rhrosa.automation.tenant.BusinessTemplates;
import com.rhrosa.automation.tenant.Slugs;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantProvisioner;
import com.rhrosa.automation.tenant.VocabularyJson;
import com.rhrosa.automation.usage.BillingCycle;
import com.rhrosa.automation.usage.PlanKind;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Leitura validada dos corpos PATCH do console: campo ausente não muda nada, campo desconhecido é erro (strict). */
final class PlatformInputs {

	private static final Pattern SLUG = Pattern.compile(Slugs.FORMAT);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private PlatformInputs() {
	}

	/** Campos que o corpo traz além dos permitidos: o Zod `.strict()` do NestJS recusa. */
	static void rejectUnknown(JsonNode body, Set<String> allowed, FieldErrors errors) {
		if (body == null || !body.isObject()) {
			errors.add("", "Corpo inválido");
			return;
		}
		for (String name : body.propertyNames()) {
			if (!allowed.contains(name)) {
				errors.add(name, "Campo desconhecido");
			}
		}
	}

	/** O que o corpo do PATCH de módulo traz; {@code null} é "não veio". */
	record ModuleChange(Boolean enabled, Integer sortOrder, Map<String, Object> config) {
	}

	static ModuleChange moduleChange(JsonNode body) {
		FieldErrors errors = new FieldErrors();
		rejectUnknown(body, Set.of("enabled", "sortOrder", "config"), errors);
		errors.throwIfAny();
		if (body.isEmpty()) {
			throw errors.add("", "Informe ao menos um campo").throwNow();
		}
		JsonFields f = new JsonFields(body, errors);
		Boolean enabled = body.has("enabled") ? f.bool("enabled") : null;
		Integer order = body.has("sortOrder") ? f.integer("sortOrder", 0, 1000, "Use um número de 0 a 1000") : null;
		Map<String, Object> config = null;
		if (body.has("config")) {
			if (body.get("config").isObject()) {
				config = JSON.convertValue(body.get("config"), new TypeReference<Map<String, Object>>() {
				});
			}
			else {
				errors.add("config", "Informe um objeto");
			}
		}
		errors.throwIfAny();
		return new ModuleChange(enabled, order, config);
	}


	// ───────────── plano ─────────────

	record PlanChange(PlanKind plan, Integer monthlyPriceCents, Integer setupFeeCents, Integer includedMessages,
			Integer overagePriceCents, BillingCycle billingCycle, java.time.LocalDate startedAt) {
	}

	static PlanChange planChange(JsonNode body) {
		FieldErrors errors = new FieldErrors();
		rejectUnknown(body, Set.of("plan", "monthlyPriceCents", "setupFeeCents", "includedMessages",
				"overagePriceCents", "billingCycle", "startedAt"), errors);
		errors.throwIfAny();
		if (body.isEmpty()) {
			throw errors.add("", "Informe ao menos um campo").throwNow();
		}
		JsonFields f = new JsonFields(body, errors);
		PlanKind plan = body.has("plan") ? enumOf(PlanKind.class, body.get("plan"), "plan", errors) : null;
		Integer monthly = body.has("monthlyPriceCents") ? f.integer("monthlyPriceCents", 0, 10_000_000, "Use de 0 a 10000000") : null;
		Integer setup = body.has("setupFeeCents") ? f.integer("setupFeeCents", 0, 10_000_000, "Use de 0 a 10000000") : null;
		Integer included = body.has("includedMessages") ? f.integer("includedMessages", 0, 10_000_000, "Use de 0 a 10000000") : null;
		Integer overage = body.has("overagePriceCents") ? f.integer("overagePriceCents", 0, 10_000, "Use de 0 a 10000") : null;
		BillingCycle cycle = body.has("billingCycle") ? enumOf(BillingCycle.class, body.get("billingCycle"), "billingCycle", errors) : null;
		java.time.LocalDate started = null;
		if (body.has("startedAt")) {
			try {
				started = java.time.LocalDate.parse(body.get("startedAt").isString() ? body.get("startedAt").asString() : "");
			}
			catch (java.time.format.DateTimeParseException e) {
				errors.add("startedAt", "Use uma data no formato AAAA-MM-DD");
			}
		}
		errors.throwIfAny();
		return new PlanChange(plan, monthly, setup, included, overage, cycle, started);
	}

	private static <E extends Enum<E>> E enumOf(Class<E> type, JsonNode node, String path, FieldErrors errors) {
		try {
			return node.isString() ? Enum.valueOf(type, node.asString()) : invalid(path, errors);
		}
		catch (IllegalArgumentException e) {
			return invalid(path, errors);
		}
	}

	private static <E> E invalid(String path, FieldErrors errors) {
		errors.add(path, "Valor inválido");
		return null;
	}

	// ───────────── nova empresa ─────────────

	record FirstAdmin(String name, String email) {
	}

	record CreateTenant(String name, String slug, Tenant.BusinessType businessType, String timezone,
			TenantProvisioner.Overrides overrides, List<String> overrideKeys, FirstAdmin firstAdmin) {
	}

	private static final String DEFAULT_TIMEZONE = "America/Sao_Paulo";
	private static final int TEMPLATE_SERVICES_MAX = 30;
	private static final int MESSAGE_MAX = 500;

	static CreateTenant createTenant(JsonNode body) {
		FieldErrors errors = new FieldErrors();
		rejectUnknown(body, Set.of("name", "slug", "businessType", "timezone", "template", "firstAdmin"), errors);
		errors.throwIfAny();
		JsonFields f = new JsonFields(body, errors);
		String name = f.text("name", 2, 80, "Informe o nome");
		String slug = body.has("slug") ? slug(f, errors) : missing("slug", "Informe o endereço", errors);
		Tenant.BusinessType type = body.has("businessType")
				? enumOf(Tenant.BusinessType.class, body.get("businessType"), "businessType", errors)
				: missing("businessType", "Informe o ramo", errors);
		String timezone = body.has("timezone") ? timezone(f, errors) : DEFAULT_TIMEZONE;
		TenantProvisioner.Overrides overrides = TenantProvisioner.Overrides.NONE;
		List<String> overrideKeys = List.of();
		if (body.has("template")) {
			JsonNode t = body.get("template");
			if (t.isObject()) {
				rejectUnknownAt(t, Set.of("services", "businessHours", "vocabulary", "messages"), "template", errors);
				overrides = new TenantProvisioner.Overrides(t.has("services") ? templateServices(t.get("services"), errors) : null,
						t.has("businessHours") ? storedHours(t.get("businessHours"), errors) : null,
						t.has("vocabulary") ? VocabularyJson.parse(t.get("vocabulary"), "template.vocabulary", errors) : null,
						t.has("messages") ? partialMessages(t.get("messages"), errors) : null);
				List<String> keys = new java.util.ArrayList<>();
				t.propertyNames().forEach(keys::add);
				overrideKeys = keys;
			}
			else {
				errors.add("template", "Informe um objeto");
			}
		}
		FirstAdmin admin = body.has("firstAdmin") ? firstAdmin(body.get("firstAdmin"), errors) : null;
		errors.throwIfAny();
		return new CreateTenant(name, slug, type, timezone, overrides, overrideKeys, admin);
	}

	private static <T> T missing(String path, String message, FieldErrors errors) {
		errors.add(path, message);
		return null;
	}

	private static void rejectUnknownAt(JsonNode node, Set<String> allowed, String prefix, FieldErrors errors) {
		for (String key : node.propertyNames()) {
			if (!allowed.contains(key)) {
				errors.add(prefix + "." + key, "Campo desconhecido");
			}
		}
	}

	private static List<BusinessTemplates.Service> templateServices(JsonNode node, FieldErrors errors) {
		if (!node.isArray() || node.size() > TEMPLATE_SERVICES_MAX) {
			errors.add("template.services", "Informe até " + TEMPLATE_SERVICES_MAX + " serviços");
			return null;
		}
		List<BusinessTemplates.Service> out = new java.util.ArrayList<>();
		for (int i = 0; i < node.size(); i++) {
			FieldErrors item = new FieldErrors();
			JsonFields f = new JsonFields(node.get(i), item);
			String name = f.text("name", 1, 24, "Informe o nome");
			String description = node.get(i).has("description") ? f.text("description", 0, 72, "Descrição inválida") : null;
			Integer minutes = f.integer("durationMinutes", 5, 600, "Use de 5 a 600 minutos");
			final int index = i;
			item.details().forEach(d -> errors.add("template.services." + index + "." + d.get("path"), d.get("message")));
			if (item.isEmpty()) {
				out.add(new BusinessTemplates.Service(name, description == null || description.isEmpty() ? null : description,
						minutes, null));
			}
		}
		return out;
	}

	private static Map<String, List<Map<String, String>>> storedHours(JsonNode node, FieldErrors errors) {
		var hours = BusinessHoursJson.parse(node, "template.businessHours", errors);
		return hours == null ? null : BusinessHoursJson.toStored(hours);
	}

	/** Só os textos que vieram; os demais ficam com o padrão. */
	private static Map<String, String> partialMessages(JsonNode node, FieldErrors errors) {
		if (!node.isObject()) {
			errors.add("template.messages", "Textos inválidos");
			return null;
		}
		Map<String, String> out = new java.util.LinkedHashMap<>();
		for (String key : node.propertyNames()) {
			if (!BotMessages.defaultsAsMap().containsKey(key)) {
				errors.add("template.messages." + key, "Campo desconhecido");
				continue;
			}
			String text = node.get(key).isString() ? node.get(key).asString() : "";
			if (text.isEmpty() || text.length() > MESSAGE_MAX) {
				errors.add("template.messages." + key, text.isEmpty() ? "Informe o texto" : "Use no máximo " + MESSAGE_MAX + " caracteres");
			}
			else {
				out.put(key, text);
			}
		}
		return out;
	}

	private static FirstAdmin firstAdmin(JsonNode node, FieldErrors errors) {
		if (!node.isObject()) {
			errors.add("firstAdmin", "Informe um objeto");
			return null;
		}
		rejectUnknownAt(node, Set.of("name", "email"), "firstAdmin", errors);
		String email = node.has("email") && node.get("email").isString() ? Normalize.email(node.get("email").asString()) : "";
		if (!email.matches(Normalize.EMAIL_REGEX)) {
			errors.add("firstAdmin.email", Normalize.EMAIL_MESSAGE);
		}
		String name = node.has("name") && node.get("name").isString() ? node.get("name").asString().trim() : null;
		if (name != null && name.length() > 80) {
			errors.add("firstAdmin.name", "Use no máximo 80 caracteres");
		}
		return new FirstAdmin(name == null || name.isEmpty() ? null : name, email);
	}

	record TenantChanges(String name, String slug, String timezone, Tenant.Status status, String reason) {
	}

	static TenantChanges tenantChanges(JsonNode body) {
		FieldErrors errors = new FieldErrors();
		rejectUnknown(body, Set.of("name", "slug", "timezone", "status", "reason"), errors);
		errors.throwIfAny();
		if (!body.propertyNames().stream().anyMatch(k -> !"reason".equals(k))) {
			throw errors.add("", "Informe ao menos um campo para alterar").throwNow();
		}
		JsonFields f = new JsonFields(body, errors);
		String name = body.has("name") ? f.text("name", 2, 80, "Informe o nome") : null;
		String slug = body.has("slug") ? slug(f, errors) : null;
		String timezone = body.has("timezone") ? timezone(f, errors) : null;
		String reason = body.has("reason") ? f.text("reason", 0, 300, "Motivo inválido") : null;
		Tenant.Status status = body.has("status") ? status(body.get("status"), errors) : null;
		errors.throwIfAny();
		return new TenantChanges(name, slug, timezone, status, reason == null || reason.isEmpty() ? null : reason);
	}

	private static String slug(JsonFields f, FieldErrors errors) {
		String raw = f.text("slug", 3, 40, "Use pelo menos 3 caracteres");
		if (raw == null) {
			return null;
		}
		String slug = raw.toLowerCase(Locale.ROOT);
		if (!SLUG.matcher(slug).matches()) {
			errors.add("slug", Slugs.FORMAT_MESSAGE);
			return null;
		}
		if (Slugs.reserved(slug)) {
			errors.add("slug", "Este endereço é reservado");
			return null;
		}
		return slug;
	}

	private static String timezone(JsonFields f, FieldErrors errors) {
		String tz = f.text("timezone", 1, 64, "Informe o fuso horário");
		if (tz != null && !ZoneId.getAvailableZoneIds().contains(tz)) {
			errors.add("timezone", "Fuso horário inválido");
			return null;
		}
		return tz;
	}

	private static Tenant.Status status(JsonNode node, FieldErrors errors) {
		try {
			return node.isString() ? Tenant.Status.valueOf(node.asString()) : fail(errors);
		}
		catch (IllegalArgumentException e) {
			return fail(errors);
		}
	}

	private static Tenant.Status fail(FieldErrors errors) {
		errors.add("status", "Use ACTIVE, SUSPENDED ou ARCHIVED");
		return null;
	}
}
