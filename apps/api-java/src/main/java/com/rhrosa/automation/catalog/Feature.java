package com.rhrosa.automation.catalog;

import java.util.Optional;

/**
 * Recursos que um plano ou complemento pode liberar. A lista fica no código porque cada recurso só existe se houver
 * código que o aplique; o console escolhe quais o plano ou o complemento libera. Hoje nenhum bloqueia nada.
 */
public enum Feature {

	/** Mensagens de WhatsApp por mês (o canal ainda não existe). */
	WHATSAPP_MESSAGES("Mensagens de WhatsApp por mês", Kind.QUOTA),
	/** Sala de videochamada interna (ainda não existe). */
	VIDEO_ROOM("Sala de videochamada", Kind.FLAG);

	/** QUOTA tem uma quantidade; FLAG só liga ou desliga. */
	public enum Kind { QUOTA, FLAG }

	private final String label;
	private final Kind kind;

	Feature(String label, Kind kind) {
		this.label = label;
		this.kind = kind;
	}

	public String label() { return label; }
	public Kind kind() { return kind; }

	public static Optional<Feature> of(String key) {
		for (Feature f : values()) {
			if (f.name().equals(key)) {
				return Optional.of(f);
			}
		}
		return Optional.empty();
	}
}
