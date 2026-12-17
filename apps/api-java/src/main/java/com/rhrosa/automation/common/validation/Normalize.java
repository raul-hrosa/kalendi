package com.rhrosa.automation.common.validation;

import java.util.Locale;

/** Limpezas de texto que os contratos aplicam antes de validar (trim, espaços repetidos, caixa). */
public final class Normalize {

	/** Telefone em E.164: +5511999990001. */
	public static final String PHONE_REGEX = "^\\+[1-9]\\d{7,14}$";
	public static final String PHONE_MESSAGE = "Use o formato internacional, ex.: +5511999990001";

	/** Mesmo formato aceito pelo contrato do NestJS (Zod): nome@dominio.tld, sem pontos duplos. */
	public static final String EMAIL_REGEX = "^(?!\\.)(?!.*\\.\\.)[A-Za-z0-9_'+\\-.]*[A-Za-z0-9_+-]@([A-Za-z0-9][A-Za-z0-9\\-]*\\.)+[A-Za-z]{2,}$";
	public static final String EMAIL_MESSAGE = "Informe um e-mail válido, como nome@exemplo.com";

	private Normalize() {
	}

	/** Apara e junta espaços repetidos; nulo continua nulo. */
	public static String person(String value) {
		return value == null ? null : value.trim().replaceAll("\\s+", " ");
	}

	/** Apara; texto vazio vira nulo. */
	public static String blankToNull(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	public static String phone(String value) {
		return value == null ? null : value.trim();
	}

	public static String email(String value) {
		return value == null ? null : value.trim().toLowerCase(Locale.ROOT);
	}
}
