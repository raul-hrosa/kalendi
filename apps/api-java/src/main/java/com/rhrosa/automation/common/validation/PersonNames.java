package com.rhrosa.automation.common.validation;

import java.util.regex.Pattern;

/** A regra de nome de pessoa, em uma função: usada pelo {@link PersonName} e pelos corpos lidos como JSON. */
public final class PersonNames {

	public static final int DEFAULT_MAX = 80;

	private static final Pattern SHAPE = Pattern.compile("^\\p{L}[\\p{L}\\p{M}' .-]*$");
	private static final Pattern LETTER = Pattern.compile("\\p{L}");

	private PersonNames() {
	}

	/** O motivo de o nome (já normalizado) ser inválido, ou {@code null} se for válido. */
	public static String violation(String value, int max) {
		if (value.isEmpty()) {
			return "Informe o nome";
		}
		if (value.length() > max) {
			return "Use no máximo " + max + " caracteres";
		}
		if (!SHAPE.matcher(value).matches()) {
			return "Use só letras, sem números ou símbolos";
		}
		if (LETTER.matcher(value).results().count() < 2) {
			return "O nome precisa ter pelo menos 2 letras";
		}
		return null;
	}
}
