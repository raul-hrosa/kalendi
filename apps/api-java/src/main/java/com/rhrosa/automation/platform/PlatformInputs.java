package com.rhrosa.automation.platform;

import java.time.ZoneId;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.web.JsonFields;
import com.rhrosa.automation.common.validation.Normalize;
import com.rhrosa.automation.tenant.Slugs;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.usage.BillingCycle;
import com.rhrosa.automation.usage.PlanKind;

import tools.jackson.databind.JsonNode;

/** Leitura validada dos corpos PATCH do console: campo ausente não muda nada, campo desconhecido é erro (strict). */
final class PlatformInputs {

	private static final Pattern SLUG = Pattern.compile(Slugs.FORMAT);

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

	// ───────────── plano ─────────────

	record Courtesy(int months, String reason) {
	}

	record PlanChange(PlanKind plan, Integer monthlyPriceCents, Integer setupFeeCents, BillingCycle billingCycle,
			java.time.LocalDate startedAt) {
	}

	/** Cortesia: de 1 a 12 meses e um motivo (fica na auditoria). */
	static Courtesy courtesy(JsonNode body) {
		FieldErrors errors = new FieldErrors();
		rejectUnknown(body, Set.of("months", "reason"), errors);
		JsonFields f = new JsonFields(body, errors);
		Integer months = f.integer("months", 1, 12, "Use de 1 a 12 meses");
		String reason = f.text("reason", 5, 300, "Informe o motivo (mínimo de 5 caracteres)");
		errors.throwIfAny();
		return new Courtesy(months, reason);
	}

	static PlanChange planChange(JsonNode body) {
		FieldErrors errors = new FieldErrors();
		rejectUnknown(body, Set.of("plan", "monthlyPriceCents", "setupFeeCents", "billingCycle", "startedAt"), errors);
		errors.throwIfAny();
		if (body.isEmpty()) {
			throw errors.add("", "Informe ao menos um campo").throwNow();
		}
		JsonFields f = new JsonFields(body, errors);
		PlanKind plan = body.has("plan") ? enumOf(PlanKind.class, body.get("plan"), "plan", errors) : null;
		Integer monthly = body.has("monthlyPriceCents") ? f.integer("monthlyPriceCents", 0, 10_000_000, "Use de 0 a 10000000") : null;
		Integer setup = body.has("setupFeeCents") ? f.integer("setupFeeCents", 0, 10_000_000, "Use de 0 a 10000000") : null;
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
		return new PlanChange(plan, monthly, setup, cycle, started);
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

	record CreateTenant(String name, String slug, String timezone, FirstAdmin firstAdmin) {
	}

	private static final String DEFAULT_TIMEZONE = "America/Sao_Paulo";

	static CreateTenant createTenant(JsonNode body) {
		FieldErrors errors = new FieldErrors();
		rejectUnknown(body, Set.of("name", "slug", "timezone", "firstAdmin"), errors);
		errors.throwIfAny();
		JsonFields f = new JsonFields(body, errors);
		String name = f.text("name", 2, 80, "Informe o nome");
		String slug = body.has("slug") ? slug(f, errors) : missing("slug", "Informe o endereço", errors);
		String timezone = body.has("timezone") ? timezone(f, errors) : DEFAULT_TIMEZONE;
		FirstAdmin admin = body.has("firstAdmin") ? firstAdmin(body.get("firstAdmin"), errors) : null;
		errors.throwIfAny();
		return new CreateTenant(name, slug, timezone, admin);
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
