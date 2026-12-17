package com.rhrosa.automation.automation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.jayway.jsonpath.JsonPath;
import com.rhrosa.automation.messaging.ChannelInput;
import com.rhrosa.automation.support.AutomationFixtures;
import com.rhrosa.automation.support.AutomationFixtures.Shop;
import com.rhrosa.automation.support.PostgresIT;

/** O motor de ponta a ponta: mensagem chega, o runner aplica o fluxo, a resposta é gravada e enviada. */
class AutomationFlowIT extends PostgresIT {

	private static final String PHONE = "+5511999990001";

	@Autowired
	InboundMessages inbound;
	@Autowired
	AutomationFixtures auto;
	@Autowired
	JdbcTemplate jdbc;

	private Received say(Shop shop, String phone, ChannelInput input) throws Exception {
		Received received = inbound.receive(new InboundMessage(shop.channelId(), phone, input, null));
		received.processed().get(15, TimeUnit.SECONDS);
		return received;
	}

	private Received say(Shop shop, String text) throws Exception {
		return say(shop, PHONE, new ChannelInput.Text(text));
	}

	private static String lastBotPayload(List<Map<String, Object>> transcript) {
		for (int i = transcript.size() - 1; i >= 0; i--) {
			if ("BOT".equals(transcript.get(i).get("sender"))) {
				return (String) transcript.get(i).get("payload");
			}
		}
		throw new AssertionError("o bot ainda não respondeu: " + transcript);
	}

	/** Escolhe a opção {@code index} (botão ou item de lista) da última resposta do bot. */
	private Received choose(Shop shop, UUID conversation, int index) throws Exception {
		String payload = lastBotPayload(auto.transcript(conversation));
		String path = payload.contains("\"buttons\"") ? "$.buttons[" + index + "]" : "$.items[" + index + "]";
		String id = JsonPath.read(payload, path + ".id");
		String title = JsonPath.read(payload, path + ".title");
		return say(shop, PHONE, new ChannelInput.Option(id, title));
	}

	private Received chooseTitle(Shop shop, UUID conversation, String title) throws Exception {
		String payload = lastBotPayload(auto.transcript(conversation));
		List<String> titles = JsonPath.read(payload, payload.contains("\"buttons\"") ? "$.buttons[*].title" : "$.items[*].title");
		return choose(shop, conversation, titles.indexOf(title));
	}

	private String one(String sql, Object... args) {
		return jdbc.queryForObject(sql, String.class, args);
	}

	private int count(String sql, Object... args) {
		return jdbc.queryForObject(sql, Integer.class, args);
	}

	// ───────────── primeira mensagem ─────────────

	@Test
	void theFirstMessageStartsAnExecutionAndShowsTheWelcomeMenu() throws Exception {
		Shop shop = auto.shop();
		Received r = say(shop, "oi");
		var transcript = auto.transcript(r.conversationId());
		assertThat(transcript).hasSize(2);
		assertThat(transcript.get(0)).containsEntry("direction", "INBOUND").containsEntry("sender", "CONTACT")
				.containsEntry("type", "TEXT").containsEntry("content", "oi").containsEntry("delivery", "DELIVERED");
		var menu = transcript.get(1);
		assertThat(menu).containsEntry("direction", "OUTBOUND").containsEntry("sender", "BOT")
				.containsEntry("type", "BUTTONS");
		assertThat((String) menu.get("content")).startsWith("Olá! Seja bem-vindo à Empresa ")
				.contains("[Agendar consulta] [Tirar dúvidas] [Falar com atendente]");
		assertThat(one("SELECT current_step || '/' || status::text FROM automation_executions WHERE conversation_id = ?",
				r.conversationId())).isEqualTo("MAIN_MENU/ACTIVE");
		assertThat(one("SELECT reason::text FROM automation_events WHERE conversation_id = ?", r.conversationId()))
				.isEqualTo("INPUT");
	}

	@Test
	void theBotReplyIsSentThroughTheChannelAfterTheCommit() throws Exception {
		Shop shop = auto.shop();
		Received r = say(shop, "oi");
		assertThat(auto.transcript(r.conversationId()).get(1)).containsEntry("delivery", "SENT");
	}

	@Test
	void theContactAndTheOpenConversationAreReused() throws Exception {
		Shop shop = auto.shop();
		Received first = say(shop, "oi");
		Received second = say(shop, "menu");
		assertThat(second.conversationId()).isEqualTo(first.conversationId());
		assertThat(count("SELECT count(*) FROM contacts WHERE tenant_id = ?", shop.tenantId())).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM conversations WHERE tenant_id = ?", shop.tenantId())).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM automation_executions WHERE conversation_id = ?",
				first.conversationId())).isEqualTo(1);
	}

	@Test
	void theSamePhoneInAnotherCompanyIsAnotherContact() throws Exception {
		Shop one = auto.shop();
		Shop two = auto.shop();
		assertThat(say(one, "oi").conversationId()).isNotEqualTo(say(two, "oi").conversationId());
		assertThat(count("SELECT count(*) FROM contacts WHERE phone = ?", PHONE)).isGreaterThanOrEqualTo(2);
	}

	@Test
	void aRedeliveredMessageIsIgnored() throws Exception {
		Shop shop = auto.shop();
		var first = inbound.receive(new InboundMessage(shop.channelId(), PHONE, new ChannelInput.Text("oi"), "wamid.1"));
		first.processed().get(15, TimeUnit.SECONDS);
		var again = inbound.receive(new InboundMessage(shop.channelId(), PHONE, new ChannelInput.Text("oi"), "wamid.1"));
		again.processed().get(15, TimeUnit.SECONDS);
		assertThat(first.duplicate()).isFalse();
		assertThat(again.duplicate()).isTrue();
		assertThat(again.messageId()).isNull();
		assertThat(again.conversationId()).isEqualTo(first.conversationId());
		assertThat(auto.transcript(first.conversationId())).hasSize(2);
	}

	@Test
	void anInactiveOrUnknownChannelIsRefused() {
		Shop shop = auto.shop();
		jdbc.update("UPDATE channel_accounts SET active = false WHERE id = ?", shop.channelId());
		assertThatThrownBy(() -> inbound.receive(new InboundMessage(shop.channelId(), PHONE,
				new ChannelInput.Text("oi"), null))).hasMessageContaining("Canal inativo");
		assertThatThrownBy(() -> inbound.receive(new InboundMessage(UUID.randomUUID(), PHONE,
				new ChannelInput.Text("oi"), null))).isInstanceOf(RuntimeException.class);
	}

	// ───────────── agendar ─────────────

	@Test
	void aFullBookingCreatesTheAppointmentTheOutcomeAndNamesTheContact() throws Exception {
		Shop shop = auto.shop();
		Received r = say(shop, "oi");
		UUID conversation = r.conversationId();
		chooseTitle(shop, conversation, "Agendar consulta");
		choose(shop, conversation, 0); // o serviço
		choose(shop, conversation, 0); // primeira data
		choose(shop, conversation, 0); // primeiro horário
		say(shop, "Maria Souza");
		chooseTitle(shop, conversation, "Confirmar");

		assertThat(one("SELECT source::text || '/' || status::text FROM appointments WHERE conversation_id = ?",
				conversation)).isEqualTo("BOT/CONFIRMED");
		assertThat(one("SELECT notes FROM appointments WHERE conversation_id = ?", conversation))
				.isEqualTo("Agendado pelo bot em nome de Maria Souza");
		assertThat(one("SELECT name FROM contacts WHERE tenant_id = ?", shop.tenantId())).isEqualTo("Maria Souza");
		assertThat(one("SELECT type FROM conversation_outcomes WHERE conversation_id = ?", conversation))
				.isEqualTo("appointment.created");
		assertThat(one("SELECT current_step FROM automation_executions WHERE conversation_id = ?", conversation))
				.isEqualTo("scheduling.COMPLETED");
		var transcript = auto.transcript(conversation);
		assertThat((String) transcript.get(transcript.size() - 1).get("content")).startsWith("Agendamento confirmado!");
	}

	@Test
	void aSlotTakenBeforeTheConfirmationIsHandledAndNothingIsBooked() throws Exception {
		Shop shop = auto.shop();
		UUID conversation = say(shop, "oi").conversationId();
		chooseTitle(shop, conversation, "Agendar consulta");
		choose(shop, conversation, 0);
		choose(shop, conversation, 0);
		choose(shop, conversation, 0);
		say(shop, "Maria Souza");
		// outra pessoa ocupa o horário antes de a Maria confirmar
		OffsetDateTime start = OffsetDateTime.parse(JsonPath.read(
				"{\"v\":\"" + one("SELECT context->'scheduling'->>'startsAt' FROM automation_executions "
						+ "WHERE conversation_id = ?", conversation) + "\"}", "$.v"));
		UUID other = jdbc.queryForObject("INSERT INTO contacts (id, tenant_id, name, phone, updated_at) VALUES "
				+ "(gen_random_uuid(), ?, 'Outro', '+5511900000099', now()) RETURNING id", UUID.class, shop.tenantId());
		jdbc.update("INSERT INTO appointments (id, tenant_id, contact_id, service_id, source, scheduled_at, ends_at, "
				+ "status, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, 'ADMIN', ?, ?, 'CONFIRMED', now())",
				shop.tenantId(), other, shop.serviceId(), start.withOffsetSameInstant(ZoneOffset.UTC),
				start.plusMinutes(30));
		chooseTitle(shop, conversation, "Confirmar");
		assertThat(count("SELECT count(*) FROM appointments WHERE conversation_id = ?", conversation)).isZero();
		assertThat(one("SELECT current_step FROM automation_executions WHERE conversation_id = ?", conversation))
				.isNotEqualTo("scheduling.COMPLETED");
		assertThat(one("SELECT mode::text FROM conversations WHERE id = ?", conversation)).isEqualTo("BOT");
	}

	// ───────────── comandos globais ─────────────

	@Test
	void askingForAnAttendantHandsOffAndTheBotStaysSilentAfterwards() throws Exception {
		Shop shop = auto.shop();
		UUID conversation = say(shop, "oi").conversationId();
		say(shop, "atendente");
		assertThat(one("SELECT mode::text FROM conversations WHERE id = ?", conversation)).isEqualTo("HUMAN");
		assertThat(one("SELECT (handed_off_at IS NOT NULL)::text FROM conversations WHERE id = ?", conversation))
				.isEqualTo("true");
		assertThat(one("SELECT reason::text FROM automation_events WHERE conversation_id = ? ORDER BY created_at DESC, id LIMIT 1",
				conversation)).isEqualTo("HANDOFF");
		int before = auto.transcript(conversation).size();
		Received silent = say(shop, "alguém aí?");
		assertThat(silent.messageId()).isNotNull();
		// a mensagem do contato é guardada, mas o bot não responde
		assertThat(auto.transcript(conversation)).hasSize(before + 1);
	}

	@Test
	void sairClosesTheConversationAndTheNextMessageOpensANewOne() throws Exception {
		Shop shop = auto.shop();
		UUID first = say(shop, "oi").conversationId();
		say(shop, "sair");
		assertThat(one("SELECT status::text FROM conversations WHERE id = ?", first)).isEqualTo("CLOSED");
		assertThat(one("SELECT (closed_at IS NOT NULL)::text FROM conversations WHERE id = ?", first)).isEqualTo("true");
		Received next = say(shop, "oi");
		assertThat(next.conversationId()).isNotEqualTo(first);
		assertThat(count("SELECT count(*) FROM contacts WHERE tenant_id = ?", shop.tenantId())).isEqualTo(1);
	}

	// ───────────── expiração, mídia e falha ─────────────

	@Test
	void anExpiredExecutionRestartsWithTheNoticeAndKeepsTheHistory() throws Exception {
		Shop shop = auto.shop();
		UUID conversation = say(shop, "oi").conversationId();
		jdbc.update("UPDATE automation_executions SET expires_at = now() - interval '1 minute' WHERE conversation_id = ?",
				conversation);
		say(shop, "oi de novo");
		assertThat(count("SELECT count(*) FROM automation_executions WHERE conversation_id = ? AND status = 'EXPIRED'",
				conversation)).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM automation_executions WHERE conversation_id = ? AND status = 'ACTIVE'",
				conversation)).isEqualTo(1);
		var transcript = auto.transcript(conversation);
		assertThat((String) transcript.get(transcript.size() - 1).get("content"))
				.startsWith("Faz um tempo que não conversamos. Vamos recomeçar?");
		assertThat(one("SELECT reason::text FROM automation_events WHERE conversation_id = ? ORDER BY created_at DESC, id LIMIT 1",
				conversation)).isEqualTo("EXPIRED");
	}

	@Test
	void mediaGetsTheUnsupportedMediaReplyWithoutStartingAnExecution() throws Exception {
		Shop shop = auto.shop();
		Received r = say(shop, PHONE, new ChannelInput.Media("audio", "media-1", null));
		var transcript = auto.transcript(r.conversationId());
		assertThat(transcript.get(0)).containsEntry("type", "MEDIA").containsEntry("content", "[audio]");
		assertThat(transcript.get(1)).containsEntry("sender", "BOT").containsEntry("type", "TEXT");
		assertThat((String) transcript.get(1).get("content")).startsWith("Ainda não consigo ouvir áudios");
		assertThat(count("SELECT count(*) FROM automation_executions WHERE conversation_id = ?", r.conversationId()))
				.isZero();
	}

	@Test
	void anUnexpectedFailureHandsOffToAHumanWithTheErrorMessage() throws Exception {
		Shop shop = auto.shop();
		// sem o fluxo cadastrado o motor não consegue começar: erro inesperado
		jdbc.update("DELETE FROM automation_flows WHERE tenant_id = ?", shop.tenantId());
		Received r = say(shop, "oi");
		assertThat(one("SELECT mode::text FROM conversations WHERE id = ?", r.conversationId())).isEqualTo("HUMAN");
		var transcript = auto.transcript(r.conversationId());
		assertThat(transcript).hasSize(2);
		assertThat((String) transcript.get(1).get("content")).startsWith("Tivemos um problema por aqui.");
	}

	@Test
	void aMenuWithOneModuleOnlyShowsThatModule() throws Exception {
		Shop shop = auto.shop(false, true);
		Received r = say(shop, "oi");
		assertThat((String) auto.transcript(r.conversationId()).get(1).get("content"))
				.contains("[Tirar dúvidas] [Falar com atendente]").doesNotContain("Agendar");
	}

	// ───────────── concorrência ─────────────

	@Test
	void messagesSentTogetherAreProcessedOneAtATime() throws Exception {
		Shop shop = auto.shop();
		say(shop, "oi");
		List<CompletableFuture<Void>> all = new java.util.ArrayList<>();
		for (int i = 0; i < 6; i++) {
			all.add(inbound.receive(new InboundMessage(shop.channelId(), PHONE, new ChannelInput.Text("menu"), null))
					.processed());
		}
		CompletableFuture.allOf(all.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);
		UUID conversation = jdbc.queryForObject("SELECT id FROM conversations WHERE tenant_id = ?", UUID.class,
				shop.tenantId());
		assertThat(count("SELECT count(*) FROM automation_executions WHERE conversation_id = ? AND status = 'ACTIVE'",
				conversation)).isEqualTo(1);
		// 1 mensagem inicial + 6 em paralelo, cada uma com sua resposta
		assertThat(count("SELECT count(*) FROM messages WHERE conversation_id = ? AND sender_type = 'BOT'",
				conversation)).isEqualTo(7);
		assertThat(count("SELECT count(*) FROM messages WHERE conversation_id = ? AND delivery_status = 'PENDING'",
				conversation)).isZero();
	}
}
