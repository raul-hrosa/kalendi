package com.rhrosa.automation.tenant;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Endereço (slug) da empresa: reservados e sugestão a partir do nome. Espelha packages/contracts platform.ts. */
public final class Slugs {

	/** Slugs que colidiriam com rotas do site. */
	public static final Set<String> RESERVED = Set.of("admin", "agenda", "api", "app", "convite", "login", "painel",
			"platform", "simulator", "suporte", "www");
	public static final String FORMAT = "^[a-z0-9]+(?:-[a-z0-9]+)*$";
	public static final String FORMAT_MESSAGE = "Use só letras minúsculas, números e hífens";

	private static final Pattern MARKS = Pattern.compile("\\p{M}+");
	private static final Pattern NOT_ALNUM = Pattern.compile("[^a-z0-9]+");

	private Slugs() {
	}

	public static boolean reserved(String slug) {
		return RESERVED.contains(slug);
	}

	/** Sem acentos, minúsculas, hífens; no máximo 40 caracteres. */
	public static String suggest(String name) {
		String plain = MARKS.matcher(Normalizer.normalize(name, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);
		String slug = NOT_ALNUM.matcher(plain).replaceAll("-").replaceAll("^-+|-+$", "");
		if (slug.length() > 40) {
			slug = slug.substring(0, 40);
		}
		return slug.replaceAll("-+$", "");
	}
}
