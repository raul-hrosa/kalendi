package com.rhrosa.automation.channels.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.rhrosa.automation.engine.Outbound;

@SuppressWarnings("unchecked")
class WhatsAppPayloadTest {

	@Test
	void plainTextHasNoLinkPreview() {
		assertThat(WhatsAppPayload.toMessage("5511999990000", new Outbound.Plain("Oi"))).isEqualTo(Map.of(
				"messaging_product", "whatsapp", "recipient_type", "individual", "to", "5511999990000",
				"type", "text", "text", Map.of("body", "Oi", "preview_url", false)));
	}

	@Test
	void buttonsBecomeAnInteractiveButtonWithReplies() {
		Map<String, Object> msg = WhatsAppPayload.toMessage("55", new Outbound.Buttons("Confirma?",
				List.of(new Outbound.Button("yes", "Confirmar"), new Outbound.Button("no", "Cancelar"))));
		Map<String, Object> interactive = (Map<String, Object>) msg.get("interactive");
		assertThat(msg.get("type")).isEqualTo("interactive");
		assertThat(interactive.get("type")).isEqualTo("button");
		assertThat(interactive.get("body")).isEqualTo(Map.of("text", "Confirma?"));
		assertThat(((Map<String, Object>) interactive.get("action")).get("buttons")).isEqualTo(List.of(
				Map.of("type", "reply", "reply", Map.of("id", "yes", "title", "Confirmar")),
				Map.of("type", "reply", "reply", Map.of("id", "no", "title", "Cancelar"))));
	}

	@Test
	void aListBecomesAnInteractiveListWithOneSection() {
		Map<String, Object> msg = WhatsAppPayload.toMessage("55", new Outbound.Choices("Escolha", "Ver serviços",
				List.of(new Outbound.Item("s1", "Dermatologia", "40 min"), new Outbound.Item("s2", "Geral"))));
		Map<String, Object> action = (Map<String, Object>) ((Map<String, Object>) msg.get("interactive")).get("action");
		assertThat(action.get("button")).isEqualTo("Ver serviços");
		List<Map<String, Object>> sections = (List<Map<String, Object>>) action.get("sections");
		assertThat(sections).hasSize(1);
		assertThat(sections.get(0).get("rows")).isEqualTo(List.of(
				Map.of("id", "s1", "title", "Dermatologia", "description", "40 min"),
				Map.of("id", "s2", "title", "Geral")));
	}

	@Test
	void clipsFieldsOverMetaLimitsWithoutSplittingAnEmoji() {
		Map<String, Object> msg = WhatsAppPayload.toMessage("55", new Outbound.Choices("x".repeat(2000), "b".repeat(30),
				List.of(new Outbound.Item("a", "t".repeat(30), "d".repeat(100)))));
		Map<String, Object> interactive = (Map<String, Object>) msg.get("interactive");
		Map<String, Object> action = (Map<String, Object>) interactive.get("action");
		Map<String, Object> row = ((List<Map<String, Object>>) ((Map<String, Object>) ((List<?>) action.get("sections"))
				.get(0)).get("rows")).get(0);
		assertThat(((String) ((Map<String, Object>) interactive.get("body")).get("text"))).hasSize(1024);
		assertThat((String) action.get("button")).hasSize(20);
		assertThat((String) row.get("title")).hasSize(24);
		assertThat((String) row.get("description")).hasSize(72);
		assertThat(WhatsAppPayload.clip("✅✅✅", 2)).isEqualTo("✅…");
	}

	@Test
	void keepsAtMostThreeButtonsAndTenListItems() {
		List<Outbound.Button> buttons = java.util.stream.IntStream.range(0, 5).mapToObj(i -> new Outbound.Button("b" + i, "B" + i)).toList();
		Map<String, Object> msg = WhatsAppPayload.toMessage("55", new Outbound.Buttons("t", buttons));
		Map<String, Object> action = (Map<String, Object>) ((Map<String, Object>) msg.get("interactive")).get("action");
		assertThat((List<?>) action.get("buttons")).hasSize(3);
		List<Outbound.Item> items = java.util.stream.IntStream.range(0, 14).mapToObj(i -> new Outbound.Item("i" + i, "I" + i)).toList();
		Map<String, Object> list = WhatsAppPayload.toMessage("55", new Outbound.Choices("t", "ver", items));
		Map<String, Object> listAction = (Map<String, Object>) ((Map<String, Object>) list.get("interactive")).get("action");
		assertThat((List<?>) ((Map<String, Object>) ((List<?>) listAction.get("sections")).get(0)).get("rows")).hasSize(10);
	}
}
