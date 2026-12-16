package com.rhrosa.automation.engine;

/** Resultado de desenhar um estado: o conteúdo a enviar, ou um redirecionamento para outro estado. */
public record Rendered(Outbound content, Goto redirect) {

	public static Rendered content(Outbound content) {
		return new Rendered(content, null);
	}

	public static Rendered redirect(Goto redirect) {
		return new Rendered(null, redirect);
	}
}
