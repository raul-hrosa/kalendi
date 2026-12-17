package com.rhrosa.automation.simulator;

import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.web.JsonFields;
import com.rhrosa.automation.messaging.ChannelInput;

import tools.jackson.databind.JsonNode;

/** O corpo de {@code POST /session/messages}: texto digitado ou escolha de botão/item de lista. */
final class SimulatorInputs {

	private static final int TEXT_MAX = 4096;
	private static final int OPTION_ID_MAX = 200;
	/** Título de item de lista do WhatsApp (o motor corta os títulos em 24). */
	private static final int OPTION_TITLE_MAX = 24;

	private SimulatorInputs() {
	}

	static ChannelInput parse(JsonNode body) {
		FieldErrors errors = new FieldErrors();
		JsonFields fields = new JsonFields(body, errors);
		JsonNode kind = body.get("kind");
		String value = kind != null && kind.isString() ? kind.asString() : "";
		ChannelInput input = switch (value) {
			case "text" -> {
				String text = fields.text("text", 1, TEXT_MAX, "Escreva uma mensagem");
				yield text == null ? null : new ChannelInput.Text(text);
			}
			case "option" -> {
				String id = fields.text("optionId", 1, OPTION_ID_MAX, "Informe a opção");
				String title = fields.text("title", 1, OPTION_TITLE_MAX, "Informe o título");
				yield id == null || title == null ? null : new ChannelInput.Option(id, title);
			}
			default -> {
				errors.add("kind", "Tipo de mensagem inválido");
				yield null;
			}
		};
		errors.throwIfAny();
		return input;
	}
}
