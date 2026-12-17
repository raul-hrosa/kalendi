package com.rhrosa.automation.channels.whatsapp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.rhrosa.automation.engine.Outbound;

/** Corpo do {@code POST /{phone_number_id}/messages} para um conteúdo do sistema (spec 4.5, envio). */
final class WhatsAppPayload {

	// Limites da Meta: ela recusa a mensagem inteira se um campo passar.
	static final int BODY_MAX = 1024;
	static final int BUTTONS_MAX = 3;
	static final int BUTTON_TITLE_MAX = 20;
	static final int LIST_ITEMS_MAX = 10;
	static final int LIST_ITEM_TITLE_MAX = 24;
	static final int LIST_ITEM_DESCRIPTION_MAX = 72;
	static final int LIST_BUTTON_LABEL_MAX = 20;

	private WhatsAppPayload() {
	}

	/** Corta pelo número de caracteres (code points, para não partir emojis) e marca o corte com reticências. */
	static String clip(String text, int max) {
		if (text.codePointCount(0, text.length()) <= max) {
			return text;
		}
		return text.substring(0, text.offsetByCodePoints(0, max - 1)) + "…";
	}

	static Map<String, Object> toMessage(String to, Outbound content) {
		Map<String, Object> message = new LinkedHashMap<>();
		message.put("messaging_product", "whatsapp");
		message.put("recipient_type", "individual");
		message.put("to", to);
		Map<String, Object> body = Map.of("text", clip(content.text(), BODY_MAX));
		switch (content) {
			case Outbound.Plain p -> {
				message.put("type", "text");
				message.put("text", Map.of("body", body.get("text"), "preview_url", false));
			}
			case Outbound.Buttons b -> {
				message.put("type", "interactive");
				List<Map<String, Object>> buttons = new ArrayList<>();
				for (Outbound.Button button : b.buttons().stream().limit(BUTTONS_MAX).toList()) {
					buttons.add(Map.of("type", "reply",
							"reply", Map.of("id", button.id(), "title", clip(button.title(), BUTTON_TITLE_MAX))));
				}
				message.put("interactive", Map.of("type", "button", "body", body, "action", Map.of("buttons", buttons)));
			}
			case Outbound.Choices c -> {
				message.put("type", "interactive");
				List<Map<String, Object>> rows = new ArrayList<>();
				for (Outbound.Item item : c.items().stream().limit(LIST_ITEMS_MAX).toList()) {
					Map<String, Object> row = new LinkedHashMap<>();
					row.put("id", item.id());
					row.put("title", clip(item.title(), LIST_ITEM_TITLE_MAX));
					if (item.description() != null && !item.description().isEmpty()) {
						row.put("description", clip(item.description(), LIST_ITEM_DESCRIPTION_MAX));
					}
					rows.add(row);
				}
				message.put("interactive", Map.of("type", "list", "body", body, "action", Map.of(
						"button", clip(c.buttonLabel(), LIST_BUTTON_LABEL_MAX), "sections", List.of(Map.of("rows", rows)))));
			}
		}
		return message;
	}
}
