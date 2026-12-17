package com.rhrosa.automation.simulator;

import java.security.SecureRandom;

/** Telefone do visitante do simulador: o que ele digita vira E.164, ou ganha um número fictício. */
final class SimulatorPhone {

	private static final SecureRandom RANDOM = new SecureRandom();

	private SimulatorPhone() {
	}

	/**
	 * Normaliza para E.164 ({@code +} e dígitos). Sem código de país (10 ou 11 dígitos), assume Brasil (+55).
	 * Devolve {@code null} se não parecer um telefone.
	 */
	static String normalize(String raw) {
		boolean hasPlus = raw.trim().startsWith("+");
		String digits = raw.replaceAll("\\D", "");
		if (!hasPlus && (digits.length() == 10 || digits.length() == 11)) {
			digits = "55" + digits;
		}
		return digits.length() < 10 || digits.length() > 15 ? null : "+" + digits;
	}

	/** Celular fictício de São Paulo: +55 11 9XXXX-XXXX. */
	static String random() {
		return String.format("+55119%08d", RANDOM.nextInt(100_000_000));
	}
}
