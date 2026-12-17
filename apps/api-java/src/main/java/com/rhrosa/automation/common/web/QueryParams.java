package com.rhrosa.automation.common.web;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.UUID;

import com.rhrosa.automation.common.error.FieldErrors;

/** Parâmetros de consulta obrigatórios: o erro vai para a lista de campos (400), nunca para uma exceção do Spring. */
public final class QueryParams {

	private QueryParams() {
	}

	public static UUID uuid(String path, String value, FieldErrors errors) {
		try {
			return UUID.fromString(value);
		}
		catch (IllegalArgumentException | NullPointerException e) {
			errors.add(path, "Identificador inválido");
			return null;
		}
	}

	/** Parâmetro opcional: ausente é válido (devolve {@code null}), presente e malformado é erro. */
	public static UUID optionalUuid(String path, String value, FieldErrors errors) {
		return value == null ? null : uuid(path, value, errors);
	}

	public static LocalDate localDate(String path, String value, FieldErrors errors) {
		try {
			return LocalDate.parse(value);
		}
		catch (DateTimeParseException | NullPointerException e) {
			errors.add(path, "Use uma data no formato AAAA-MM-DD");
			return null;
		}
	}
}
