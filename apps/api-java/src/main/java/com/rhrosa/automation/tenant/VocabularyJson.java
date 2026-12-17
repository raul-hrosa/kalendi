package com.rhrosa.automation.tenant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.rhrosa.automation.common.error.FieldErrors;

import tools.jackson.databind.JsonNode;

/** Vocabulário da empresa ({@code customer}, {@code service}, {@code services}, {@code appointment}) vindo de um corpo JSON. */
public final class VocabularyJson {

	static final List<String> KEYS = List.of("customer", "service", "services", "appointment");
	private static final int MAX = 40;

	private VocabularyJson() {
	}

	/** Os quatro termos aparados, ou {@code null} registrando cada problema em {@code path.termo}. */
	public static Map<String, String> parse(JsonNode node, String path, FieldErrors errors) {
		Map<String, String> out = new LinkedHashMap<>();
		boolean ok = true;
		for (String key : KEYS) {
			JsonNode value = node != null && node.isObject() ? node.get(key) : null;
			String text = value != null && value.isString() ? value.asString().trim() : "";
			if (text.isEmpty() || text.length() > MAX) {
				errors.add(path + "." + key, text.isEmpty() ? "Informe o termo" : "Use no máximo " + MAX + " caracteres");
				ok = false;
			}
			out.put(key, text);
		}
		return ok ? out : null;
	}
}
