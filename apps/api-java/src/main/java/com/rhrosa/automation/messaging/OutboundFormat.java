package com.rhrosa.automation.messaging;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import com.rhrosa.automation.conversations.MessageType;
import com.rhrosa.automation.engine.Outbound;

/** Como uma resposta do bot é gravada: texto legível, tipo e conteúdo original (formato do NestJS). */
public final class OutboundFormat {

	/** Maior texto de um balão. */
	static final int MAX_BODY = 1024;

	private OutboundFormat() {
	}

	public static MessageType type(Outbound content) {
		return switch (content) {
			case Outbound.Plain p -> MessageType.TEXT;
			case Outbound.Buttons b -> MessageType.BUTTONS;
			case Outbound.Choices c -> MessageType.LIST;
		};
	}

	/** Texto legível, usado em {@code Message.content} (busca e histórico). */
	public static String plainText(Outbound content) {
		return switch (content) {
			case Outbound.Plain p -> p.text();
			case Outbound.Buttons b -> b.text() + "\n"
					+ String.join(" ", b.buttons().stream().map(x -> "[" + x.title() + "]").toList());
			case Outbound.Choices c -> c.text() + "\n" + String.join("\n", IntStream.range(0, c.items().size())
					.mapToObj(i -> (i + 1) + ". " + c.items().get(i).title()).toList());
		};
	}

	/** O conteúdo como JSON, na forma que o NestJS grava e os canais leem. */
	public static Map<String, Object> payload(Outbound content) {
		Map<String, Object> out = new LinkedHashMap<>();
		switch (content) {
			case Outbound.Plain p -> {
				out.put("type", "text");
				out.put("text", p.text());
			}
			case Outbound.Buttons b -> {
				out.put("type", "buttons");
				out.put("text", b.text());
				out.put("buttons", b.buttons().stream()
						.map(x -> Map.<String, Object>of("id", x.id(), "title", x.title())).toList());
			}
			case Outbound.Choices c -> {
				out.put("type", "list");
				out.put("text", c.text());
				out.put("buttonLabel", c.buttonLabel());
				out.put("items", c.items().stream().map(OutboundFormat::item).toList());
			}
		}
		return out;
	}

	private static Map<String, Object> item(Outbound.Item item) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("id", item.id());
		out.put("title", item.title());
		if (item.description() != null) {
			out.put("description", item.description());
		}
		return out;
	}

	/** O caminho de volta: do JSON gravado para o conteúdo que o canal envia. */
	@SuppressWarnings("unchecked")
	public static Outbound fromPayload(Map<String, Object> payload) {
		String text = (String) payload.get("text");
		return switch ((String) payload.get("type")) {
			case "text" -> new Outbound.Plain(text);
			case "buttons" -> new Outbound.Buttons(text, ((List<Map<String, Object>>) payload.get("buttons")).stream()
					.map(b -> new Outbound.Button((String) b.get("id"), (String) b.get("title"))).toList());
			case "list" -> new Outbound.Choices(text, (String) payload.get("buttonLabel"),
					((List<Map<String, Object>>) payload.get("items")).stream().map(i -> new Outbound.Item(
							(String) i.get("id"), (String) i.get("title"), (String) i.get("description"))).toList());
			default -> throw new IllegalArgumentException("Conteúdo desconhecido: " + payload.get("type"));
		};
	}

	/**
	 * Junta textos consecutivos ao próximo balão, se couber (spec 5.9, regra 3). Ex.: [texto, botões] vira um único
	 * balão de botões com o texto no corpo.
	 */
	public static List<Outbound> merge(List<Outbound> replies) {
		List<Outbound> out = new ArrayList<>();
		for (Outbound reply : replies) {
			Outbound previous = out.isEmpty() ? null : out.get(out.size() - 1);
			if (previous instanceof Outbound.Plain plain) {
				String joined = plain.text() + "\n\n" + reply.text();
				if (joined.length() <= MAX_BODY) {
					out.set(out.size() - 1, reply.withText(joined));
					continue;
				}
			}
			out.add(reply);
		}
		return out;
	}
}
