package com.rhrosa.automation.messaging;

import java.util.LinkedHashMap;
import java.util.Map;

import com.rhrosa.automation.conversations.MessageType;
import com.rhrosa.automation.engine.Inbound;

/** O que chega de um canal: texto, escolha de botão/item de lista, ou mídia (que o motor não interpreta). */
public sealed interface ChannelInput {

	record Text(String text) implements ChannelInput {
	}

	record Option(String optionId, String title) implements ChannelInput {
	}

	/** Áudio, imagem, documento: só o runner responde, avisando que ainda não entende. */
	record Media(String mediaType, String mediaId, String caption) implements ChannelInput {
	}

	/** Como o motor enxerga a entrada; mídia não chega ao motor. */
	default Inbound toEngine() {
		return switch (this) {
			case Text t -> new Inbound.Text(t.text());
			case Option o -> new Inbound.Option(o.optionId(), o.title());
			case Media m -> throw new IllegalStateException("Mídia não vai para o motor");
		};
	}

	default MessageType messageType() {
		return switch (this) {
			case Text t -> MessageType.TEXT;
			case Option o -> MessageType.OPTION_REPLY;
			case Media m -> MessageType.MEDIA;
		};
	}

	/** Texto legível, como aparece no histórico do painel. */
	default String content() {
		return switch (this) {
			case Text t -> t.text();
			case Option o -> o.title();
			case Media m -> m.caption() != null ? m.caption() : "[" + m.mediaType() + "]";
		};
	}

	/** Estrutura original (a escolha ou a mídia); texto simples não tem. */
	default Map<String, Object> payload() {
		Map<String, Object> out = new LinkedHashMap<>();
		switch (this) {
			case Text t -> {
				return null;
			}
			case Option o -> {
				out.put("kind", "option");
				out.put("optionId", o.optionId());
				out.put("title", o.title());
			}
			case Media m -> {
				out.put("kind", "media");
				out.put("mediaType", m.mediaType());
				out.put("mediaId", m.mediaId());
				if (m.caption() != null) {
					out.put("caption", m.caption());
				}
			}
		}
		return out;
	}
}
