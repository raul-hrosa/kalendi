package com.rhrosa.automation.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Leitor do arquivo {@code .env}: sempre em UTF-8 (o carregador de {@code .properties} do Spring usa ISO-8859-1 e
 * estraga acentos, como em "Visão Psi") e com aspas opcionais. Só linhas inteiras de comentário são ignoradas: um
 * {@code #} no meio do valor faz parte dele, porque senhas podem tê-lo.
 */
final class Dotenv {

	private Dotenv() {
	}

	static Map<String, String> read(Path file) {
		if (!Files.isRegularFile(file)) {
			return Map.of();
		}
		try {
			return parse(Files.readString(file, StandardCharsets.UTF_8));
		} catch (IOException e) {
			throw new UncheckedIOException("Não foi possível ler " + file, e);
		}
	}

	static Map<String, String> parse(String content) {
		Map<String, String> values = new LinkedHashMap<>();
		String text = content.startsWith("﻿") ? content.substring(1) : content;
		for (String raw : text.split("\\R")) {
			String line = raw.strip();
			if (line.isEmpty() || line.startsWith("#")) {
				continue;
			}
			if (line.startsWith("export ")) {
				line = line.substring("export ".length()).stripLeading();
			}
			int eq = line.indexOf('=');
			if (eq <= 0) {
				continue;
			}
			values.put(line.substring(0, eq).strip(), unquote(line.substring(eq + 1).strip()));
		}
		return values;
	}

	private static String unquote(String value) {
		if (value.length() >= 2) {
			char first = value.charAt(0);
			if ((first == '"' || first == '\'') && value.charAt(value.length() - 1) == first) {
				return value.substring(1, value.length() - 1);
			}
		}
		return value;
	}
}
