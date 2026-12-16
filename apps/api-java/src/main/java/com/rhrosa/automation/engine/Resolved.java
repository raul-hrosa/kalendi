package com.rhrosa.automation.engine;

/** Entrada já interpretada: opção reconhecida e/ou texto normalizado ({@code raw} é o texto original). */
public record Resolved(String optionId, String text, String raw) {

	static Resolved option(String optionId) {
		return new Resolved(optionId, null, null);
	}

	static Resolved text(String text, String raw) {
		return new Resolved(null, text, raw);
	}
}
