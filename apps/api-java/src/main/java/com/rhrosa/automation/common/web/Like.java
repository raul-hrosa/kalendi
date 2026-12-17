package com.rhrosa.automation.common.web;

/** Texto de busca como padrão LIKE literal (com {@code escape '!'}): % e _ digitados não viram curingas. */
public final class Like {

	private Like() {
	}

	public static String contains(String text) {
		return "%" + escape(text) + "%";
	}

	public static String startsWith(String text) {
		return escape(text) + "%";
	}

	private static String escape(String text) {
		return text.replace("!", "!!").replace("%", "!%").replace("_", "!_");
	}
}
