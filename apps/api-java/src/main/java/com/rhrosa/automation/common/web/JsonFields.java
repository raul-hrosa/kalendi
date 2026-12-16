package com.rhrosa.automation.common.web;

import com.rhrosa.automation.common.error.FieldErrors;

import tools.jackson.databind.JsonNode;

/**
 * Leitura validada dos campos de um corpo PATCH. Em atualização parcial, campo ausente é diferente de
 * {@code null} explícito, o que records com Bean Validation não distinguem. Cada leitor devolve o valor, ou
 * {@code null} registrando o erro em {@link FieldErrors}.
 */
public final class JsonFields {

	private final JsonNode body;
	private final FieldErrors errors;

	public JsonFields(JsonNode body, FieldErrors errors) {
		this.body = body;
		this.errors = errors;
	}

	public boolean has(String name) {
		return body.has(name);
	}

	public JsonNode get(String name) {
		return body.get(name);
	}

	/** Texto aparado, de {@code min} a {@code max} caracteres. */
	public String text(String name, int min, int max, String emptyMessage) {
		JsonNode node = body.get(name);
		String value = node != null && node.isString() ? node.asString().trim() : "";
		if (value.length() < min) {
			errors.add(name, emptyMessage);
			return null;
		}
		if (value.length() > max) {
			errors.add(name, "Use no máximo " + max + " caracteres");
			return null;
		}
		return value;
	}

	public Integer integer(String name, int min, int max, String message) {
		JsonNode node = body.get(name);
		if (node == null || !node.isIntegralNumber() || node.asInt() < min || node.asInt() > max) {
			errors.add(name, message);
			return null;
		}
		return node.asInt();
	}

	public Boolean bool(String name) {
		JsonNode node = body.get(name);
		if (node == null || !node.isBoolean()) {
			errors.add(name, "Valor inválido");
			return null;
		}
		return node.asBoolean();
	}
}
