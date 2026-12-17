package com.rhrosa.automation.platform;

import java.time.ZoneId;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.web.JsonFields;
import com.rhrosa.automation.tenant.Slugs;
import com.rhrosa.automation.tenant.Tenant;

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

	record TenantChanges(String name, String slug, String timezone, Tenant.Status status, String reason) {
	}

	static TenantChanges tenantChanges(JsonNode body) {
		FieldErrors errors = new FieldErrors();
		rejectUnknown(body, Set.of("name", "slug", "timezone", "status", "reason"), errors);
		errors.throwIfAny();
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
