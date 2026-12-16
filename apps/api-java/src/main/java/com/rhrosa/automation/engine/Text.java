package com.rhrosa.automation.engine;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Comparação de texto livre: minúsculas, sem acentos e sem pontuação. */
public final class Text {

	private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
	private static final Pattern NOT_WORD = Pattern.compile("[^\\p{L}\\p{N}\\s]");
	private static final Pattern SPACES = Pattern.compile("\\s+");

	private Text() {
	}

	public static String normalize(String text) {
		String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD);
		String plain = DIACRITICS.matcher(decomposed).replaceAll("").toLowerCase(Locale.ROOT);
		return SPACES.matcher(NOT_WORD.matcher(plain).replaceAll(" ")).replaceAll(" ").strip();
	}

	/**
	 * A palavra-chave aparece no começo de uma palavra do texto. Aceita variações no fim ("abre" casa com
	 * "abrem", "horario" com "horarios") sem casar no meio ("pix" não casa com "apix").
	 */
	public static boolean containsKeyword(String normalizedText, String keyword) {
		String k = normalize(keyword);
		if (k.length() < 3) {
			return false;
		}
		return (" " + normalizedText).contains(" " + k);
	}

	public static String capitalize(String text) {
		return text.isEmpty() ? text : text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
	}

	/** Corta no limite com reticências. Garante os limites do WhatsApp em textos montados. */
	public static String fit(String text, int max) {
		return text.length() <= max ? text : text.substring(0, max - 1).stripTrailing() + "…";
	}
}
