package com.rhrosa.automation.mail;

import java.util.List;

/**
 * Conteúdo de um e-mail, antes de virar texto e HTML. Um botão opcional leva ao {@code cta}; a {@code note} é o aviso
 * em letra menor no fim (validade do link, "se não foi você").
 */
public record EmailContent(String heading, List<String> paragraphs, Cta cta, String note) {

	public record Cta(String label, String url) {
	}

	public static EmailContent of(String heading, String... paragraphs) {
		return new EmailContent(heading, List.of(paragraphs), null, null);
	}

	public EmailContent withCta(String label, String url) {
		return new EmailContent(heading, paragraphs, new Cta(label, url), note);
	}

	public EmailContent withNote(String note) {
		return new EmailContent(heading, paragraphs, cta, note);
	}

	/** Versão em texto puro: parágrafos, o botão como "rótulo: link" e a nota. */
	public String toText() {
		StringBuilder text = new StringBuilder(String.join("\n\n", paragraphs));
		if (cta != null) {
			text.append("\n\n").append(cta.label()).append(": ").append(cta.url());
		}
		if (note != null) {
			text.append("\n\n").append(note);
		}
		return text.toString();
	}
}
