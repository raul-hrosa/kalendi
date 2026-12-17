package com.rhrosa.automation.conversations;

import java.util.UUID;

import com.rhrosa.automation.common.error.FieldErrors;

/** Leitura de parâmetros de consulta: cada erro entra em {@link FieldErrors} com o nome do parâmetro. */
final class Query {

	private Query() {
	}

	static <E extends Enum<E>> E enumValue(String name, String value, Class<E> type, FieldErrors errors) {
		if (value == null) {
			return null;
		}
		try {
			return Enum.valueOf(type, value);
		}
		catch (IllegalArgumentException e) {
			errors.add(name, "Valor inválido");
			return null;
		}
	}

	static UUID uuid(String name, String value, FieldErrors errors) {
		if (value == null) {
			return null;
		}
		try {
			return UUID.fromString(value);
		}
		catch (IllegalArgumentException e) {
			errors.add(name, "Identificador inválido");
			return null;
		}
	}

	static int integer(String name, String value, int min, int max, int fallback, FieldErrors errors) {
		if (value == null) {
			return fallback;
		}
		try {
			int parsed = Integer.parseInt(value);
			if (parsed < min || parsed > max) {
				errors.add(name, "Use de " + min + " a " + max);
				return fallback;
			}
			return parsed;
		}
		catch (NumberFormatException e) {
			errors.add(name, "Use um número inteiro");
			return fallback;
		}
	}
}
