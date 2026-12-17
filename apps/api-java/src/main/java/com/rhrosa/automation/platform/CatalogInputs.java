package com.rhrosa.automation.platform;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import com.rhrosa.automation.catalog.Feature;
import com.rhrosa.automation.catalog.FeatureGrant;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.web.JsonFields;

import tools.jackson.databind.JsonNode;

/** Leitura validada dos corpos do cadastro de planos e complementos; campo ausente num PATCH não muda nada. */
final class CatalogInputs {

	static final Pattern KEY = Pattern.compile("^[A-Z][A-Z0-9_]{1,29}$");
	static final int MAX_PRICE_CENTS = 1_000_000;
	/** Posição de quem não informa: vai para o fim da lista. */
	static final int DEFAULT_SORT_ORDER = 100;

	private static final Set<String> COMMON = Set.of("name", "description", "monthlyPriceCents", "active", "sortOrder",
			"features");

	private CatalogInputs() {
	}

	/** {@code null} nas listas e no texto quer dizer "não veio"; {@code descriptionGiven} separa de "veio vazio". */
	record Item(String key, String name, boolean descriptionGiven, String description, Integer monthlyPriceCents,
			Boolean active, Integer sortOrder, Set<String> addonKeys, List<FeatureGrant> features) {
	}

	static Item parse(JsonNode body, boolean create, boolean plan) {
		FieldErrors errors = new FieldErrors();
		Set<String> allowed = new HashSet<>(COMMON);
		if (create) {
			allowed.add("key");
		}
		if (plan) {
			allowed.add("addonKeys");
		}
		PlatformInputs.rejectUnknown(body, allowed, errors);
		if (!body.isObject()) {
			errors.throwIfAny();
		}
		JsonFields f = new JsonFields(body, errors);
		String key = null;
		if (create) {
			key = f.text("key", 1, 30, "Informe a chave");
			if (key != null && !KEY.matcher(key).matches()) {
				errors.add("key", "Use de 2 a 30 caracteres: letras maiúsculas, números e _, começando por letra");
				key = null;
			}
		}
		String name = create || body.has("name") ? f.text("name", 1, 60, "Informe o nome") : null;
		boolean descriptionGiven = body.has("description");
		String description = descriptionGiven ? description(body.get("description"), errors) : null;
		Integer price = create || body.has("monthlyPriceCents")
				? f.integer("monthlyPriceCents", 0, MAX_PRICE_CENTS, "Informe o valor em centavos, de 0 a 1.000.000")
				: null;
		Boolean active = body.has("active") ? f.bool("active") : null;
		Integer sortOrder = body.has("sortOrder") ? f.integer("sortOrder", 0, 10_000, "Use de 0 a 10.000") : null;
		Set<String> addonKeys = plan && body.has("addonKeys") ? addonKeys(body.get("addonKeys"), errors) : null;
		List<FeatureGrant> features = body.has("features") ? features(body.get("features"), errors) : null;
		if (!create && errors.isEmpty() && !touchesAnything(body)) {
			errors.add("", "Informe ao menos um campo para alterar");
		}
		errors.throwIfAny();
		return new Item(key, name, descriptionGiven, description, price, active, sortOrder, addonKeys, features);
	}

	private static boolean touchesAnything(JsonNode body) {
		return body.propertyNames().iterator().hasNext();
	}

	private static String description(JsonNode node, FieldErrors errors) {
		if (node.isNull()) {
			return null;
		}
		if (!node.isString()) {
			errors.add("description", "Texto inválido");
			return null;
		}
		String value = node.asString().trim();
		if (value.length() > 200) {
			errors.add("description", "Use no máximo 200 caracteres");
			return null;
		}
		return value.isEmpty() ? null : value;
	}

	private static Set<String> addonKeys(JsonNode node, FieldErrors errors) {
		if (!node.isArray()) {
			errors.add("addonKeys", "Envie uma lista de chaves");
			return null;
		}
		Set<String> keys = new LinkedHashSet<>();
		for (int i = 0; i < node.size(); i++) {
			JsonNode item = node.get(i);
			String path = "addonKeys[" + i + "]";
			if (!item.isString() || !KEY.matcher(item.asString()).matches()) {
				errors.add(path, "Chave inválida");
			}
			else if (!keys.add(item.asString())) {
				errors.add(path, "Chave repetida");
			}
		}
		return keys;
	}

	private static List<FeatureGrant> features(JsonNode node, FieldErrors errors) {
		if (!node.isArray()) {
			errors.add("features", "Envie uma lista de recursos");
			return null;
		}
		List<FeatureGrant> grants = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (int i = 0; i < node.size(); i++) {
			JsonNode item = node.get(i);
			String at = "features[" + i + "]";
			if (!item.isObject()) {
				errors.add(at, "Recurso inválido");
				continue;
			}
			for (String name : item.propertyNames()) {
				if (!name.equals("key") && !name.equals("quota")) {
					errors.add(at + "." + name, "Campo desconhecido");
				}
			}
			Feature feature = item.path("key").isString() ? Feature.of(item.path("key").asString()).orElse(null) : null;
			if (feature == null) {
				errors.add(at + ".key", "Recurso desconhecido");
				continue;
			}
			if (!seen.add(feature.name())) {
				errors.add(at + ".key", "Recurso repetido");
				continue;
			}
			JsonNode quota = item.get("quota");
			if (feature.kind() == Feature.Kind.FLAG) {
				if (quota != null && !quota.isNull()) {
					errors.add(at + ".quota", "Este recurso só liga ou desliga, sem quantidade");
					continue;
				}
				grants.add(new FeatureGrant(feature.name(), null));
			}
			else if (quota == null || !quota.isIntegralNumber() || quota.asInt() < 1 || quota.asInt() > 1_000_000) {
				errors.add(at + ".quota", "Informe a quantidade, de 1 a 1.000.000");
			}
			else {
				grants.add(new FeatureGrant(feature.name(), quota.asInt()));
			}
		}
		return grants;
	}
}
