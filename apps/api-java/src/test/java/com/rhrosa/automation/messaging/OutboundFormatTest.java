package com.rhrosa.automation.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.rhrosa.automation.conversations.MessageType;
import com.rhrosa.automation.engine.Outbound;

/** Como cada resposta do bot vira texto legível, tipo e conteúdo original (portado de message-format.ts). */
class OutboundFormatTest {

	private static final Outbound.Buttons BUTTONS = new Outbound.Buttons("Escolha:",
			List.of(new Outbound.Button("a", "Agendar"), new Outbound.Button("b", "Dúvidas")));
	private static final Outbound.Choices CHOICES = new Outbound.Choices("Qual?", "Ver",
			List.of(new Outbound.Item("1", "Clínica geral", "30 min"), new Outbound.Item("2", "Dermatologia")));

	@Test
	void plainTextIsTheBodyOnItsOwn() {
		assertThat(OutboundFormat.plainText(new Outbound.Plain("Olá"))).isEqualTo("Olá");
		assertThat(OutboundFormat.type(new Outbound.Plain("Olá"))).isEqualTo(MessageType.TEXT);
	}

	@Test
	void buttonsListTheirTitlesInBrackets() {
		assertThat(OutboundFormat.plainText(BUTTONS)).isEqualTo("Escolha:\n[Agendar] [Dúvidas]");
		assertThat(OutboundFormat.type(BUTTONS)).isEqualTo(MessageType.BUTTONS);
	}

	@Test
	void choicesAreNumbered() {
		assertThat(OutboundFormat.plainText(CHOICES)).isEqualTo("Qual?\n1. Clínica geral\n2. Dermatologia");
		assertThat(OutboundFormat.type(CHOICES)).isEqualTo(MessageType.LIST);
	}

	@Test
	void thePayloadKeepsTheNestJsShape() {
		assertThat(OutboundFormat.payload(new Outbound.Plain("Olá"))).isEqualTo(Map.of("type", "text", "text", "Olá"));
		assertThat(OutboundFormat.payload(BUTTONS)).isEqualTo(Map.of("type", "buttons", "text", "Escolha:", "buttons",
				List.of(Map.of("id", "a", "title", "Agendar"), Map.of("id", "b", "title", "Dúvidas"))));
		assertThat(OutboundFormat.payload(CHOICES)).isEqualTo(Map.of("type", "list", "text", "Qual?", "buttonLabel",
				"Ver", "items", List.of(Map.of("id", "1", "title", "Clínica geral", "description", "30 min"),
						Map.of("id", "2", "title", "Dermatologia"))));
	}

	@Test
	void aTextJoinsTheNextBubbleWhenItFits() {
		List<Outbound> merged = OutboundFormat.merge(List.of(new Outbound.Plain("Aviso"), BUTTONS));
		assertThat(merged).containsExactly(new Outbound.Buttons("Aviso\n\nEscolha:", BUTTONS.buttons()));
	}

	@Test
	void aTextThatWouldOverflowStaysApart() {
		Outbound.Plain longText = new Outbound.Plain("x".repeat(1000));
		List<Outbound> merged = OutboundFormat.merge(List.of(longText, new Outbound.Plain("y".repeat(30))));
		assertThat(merged).hasSize(2);
	}

	@Test
	void onlyAPlainTextIsMergedIntoTheNextOne() {
		List<Outbound> merged = OutboundFormat.merge(List.of(BUTTONS, new Outbound.Plain("depois")));
		assertThat(merged).containsExactly(BUTTONS, new Outbound.Plain("depois"));
	}

	@Test
	void severalConsecutiveTextsCollapseIntoOne() {
		List<Outbound> merged = OutboundFormat.merge(
				List.of(new Outbound.Plain("um"), new Outbound.Plain("dois"), new Outbound.Plain("três")));
		assertThat(merged).containsExactly(new Outbound.Plain("um\n\ndois\n\ntrês"));
	}
}
