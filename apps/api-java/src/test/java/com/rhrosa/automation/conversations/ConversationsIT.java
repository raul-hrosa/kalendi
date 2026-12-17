package com.rhrosa.automation.conversations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.jayway.jsonpath.JsonPath;
import com.rhrosa.automation.automation.InboundMessage;
import com.rhrosa.automation.automation.InboundMessages;
import com.rhrosa.automation.automation.Received;
import com.rhrosa.automation.messaging.ChannelInput;
import com.rhrosa.automation.support.AutomationFixtures;
import com.rhrosa.automation.support.AutomationFixtures.Shop;
import com.rhrosa.automation.support.PostgresIT;

/** Conversas e mensagens do painel (spec 7.3): lista, detalhe, polling, envio, assumir, devolver e encerrar. */
class ConversationsIT extends PostgresIT {

	private static final String PHONE = "+5511999990001";

	@Autowired
	MockMvc mvc;
	@Autowired
	AutomationFixtures auto;
	@Autowired
	InboundMessages inbound;
	@Autowired
	JdbcTemplate jdbc;

	private Received say(Shop shop, String phone, String text) throws Exception {
		return say(shop.channelId(), phone, text);
	}

	private Received say(UUID channel, String phone, String text) throws Exception {
		Received r = inbound.receive(
				new InboundMessage(channel, phone, new ChannelInput.Text(text), UUID.randomUUID().toString()));
		r.processed().get();
		return r;
	}

	private ResultActions fetch(Shop shop, String path) throws Exception {
		return mvc.perform(MockMvcRequestBuilders.get("/api/v1/conversations" + path).header("Authorization", shop.session().bearer()));
	}

	private ResultActions send(Shop shop, String path, HttpMethodCall method, String json) throws Exception {
		var request = method == HttpMethodCall.POST ? post("/api/v1/conversations" + path)
				: patch("/api/v1/conversations" + path);
		return mvc.perform(request.header("Authorization", shop.session().bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private enum HttpMethodCall {
		POST, PATCH
	}

	private String text(String s) {
		return "{\"text\":\"" + s + "\"}";
	}

	private String one(String sql, Object... args) {
		return jdbc.queryForObject(sql, String.class, args);
	}

	// ───────────── lista ─────────────

	@Test
	void listsConversationsWithContactLastMessageAndExecution() throws Exception {
		Shop shop = auto.shop();
		UUID conversation = say(shop, PHONE, "oi").conversationId();

		fetch(shop, "").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)))
				.andExpect(jsonPath("$.items[0].id").value(conversation.toString()))
				.andExpect(jsonPath("$.items[0].status").value("OPEN"))
				.andExpect(jsonPath("$.items[0].mode").value("BOT"))
				.andExpect(jsonPath("$.items[0].channelType").value("SIMULATOR"))
				.andExpect(jsonPath("$.items[0].contact.phone").value(PHONE))
				.andExpect(jsonPath("$.items[0].assignedUser").value(nullValue()))
				.andExpect(jsonPath("$.items[0].lastMessage.senderType").value("BOT"))
				.andExpect(jsonPath("$.items[0].execution.status").value("ACTIVE"))
				.andExpect(jsonPath("$.items[0].execution.currentStep").value("MAIN_MENU"))
				.andExpect(jsonPath("$.items[0].handedOffAt").value(nullValue()))
				.andExpect(jsonPath("$.nextCursor").value(nullValue()));
	}

	@Test
	void filtersByStatusAndMode() throws Exception {
		Shop shop = auto.shop();
		say(shop, "+5511999990001", "oi");
		UUID human = say(shop, "+5511999990002", "oi").conversationId();
		say(shop, "+5511999990002", "atendente");
		UUID closed = say(shop, "+5511999990003", "oi").conversationId();
		say(shop, "+5511999990003", "sair");

		assertThat(ids(fetch(shop, "?status=OPEN&mode=BOT"))).hasSize(1);
		assertThat(ids(fetch(shop, "?status=OPEN&mode=HUMAN"))).containsExactly(human.toString());
		assertThat(ids(fetch(shop, "?status=CLOSED"))).containsExactly(closed.toString());
		assertThat(ids(fetch(shop, ""))).hasSize(3);
		fetch(shop, "?status=nada").andExpect(status().isBadRequest());
	}

	@Test
	void paginatesByCursorNewestFirst() throws Exception {
		Shop shop = auto.shop();
		UUID a = say(shop, "+5511999990001", "oi").conversationId();
		UUID b = say(shop, "+5511999990002", "oi").conversationId();
		UUID c = say(shop, "+5511999990003", "oi").conversationId();

		ResultActions first = fetch(shop, "?limit=2").andExpect(jsonPath("$.items", hasSize(2)));
		String body = first.andReturn().getResponse().getContentAsString();
		assertThat(ids(body)).containsExactly(c.toString(), b.toString());
		String cursor = JsonPath.read(body, "$.nextCursor");
		assertThat(ids(fetch(shop, "?limit=2&cursor=" + cursor))).containsExactly(a.toString());
		fetch(shop, "?limit=0").andExpect(status().isBadRequest());
		fetch(shop, "?limit=101").andExpect(status().isBadRequest());
	}

	@Test
	void countsOpenAndWaitingForAHuman() throws Exception {
		Shop shop = auto.shop();
		say(shop, "+5511999990001", "oi");
		say(shop, "+5511999990002", "oi");
		say(shop, "+5511999990002", "atendente");
		say(shop, "+5511999990003", "oi");
		say(shop, "+5511999990003", "sair");

		fetch(shop, "/summary").andExpect(status().isOk()).andExpect(jsonPath("$.open").value(2))
				.andExpect(jsonPath("$.waitingHuman").value(1));
	}

	@Test
	void aCompanyNeverSeesAnotherCompanysConversations() throws Exception {
		Shop mine = auto.shop();
		Shop theirs = auto.shop();
		UUID other = say(theirs, PHONE, "oi").conversationId();

		assertThat(ids(fetch(mine, ""))).isEmpty();
		fetch(mine, "/summary").andExpect(jsonPath("$.open").value(0));
		fetch(mine, "/" + other).andExpect(status().isNotFound());
		fetch(mine, "/" + other + "/messages").andExpect(status().isNotFound());
		send(mine, "/" + other + "/messages", HttpMethodCall.POST, text("oi")).andExpect(status().isNotFound());
		send(mine, "/" + other + "/close", HttpMethodCall.PATCH, "{}").andExpect(status().isNotFound());
	}

	// ───────────── detalhe ─────────────

	@Test
	void detailCarriesContactEmailAppointmentsAndNoWindowOnTheSimulator() throws Exception {
		Shop shop = auto.shop();
		UUID conversation = say(shop, PHONE, "oi").conversationId();

		fetch(shop, "/" + conversation).andExpect(status().isOk())
				.andExpect(jsonPath("$.contact.email").value(nullValue()))
				.andExpect(jsonPath("$.replyWindowEndsAt").value(nullValue()))
				.andExpect(jsonPath("$.lastInboundAt").isString()).andExpect(jsonPath("$.appointments", hasSize(0)));
		fetch(shop, "/" + UUID.randomUUID()).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.message").value("Conversa não encontrado"));
		fetch(shop, "/nao-e-uuid").andExpect(status().isNotFound());
	}

	@Test
	void whatsappShowsWhenTheTwentyFourHourWindowEnds() throws Exception {
		Shop shop = auto.shop();
		UUID whatsapp = auto.channel(shop.tenantId(), "WHATSAPP_CLOUD");
		UUID conversation = say(whatsapp, PHONE, "oi").conversationId();
		Instant lastInbound = jdbc.queryForObject("SELECT last_inbound_at FROM conversations WHERE id = ?",
				java.sql.Timestamp.class, conversation).toInstant();

		String ends = JsonPath.read(fetch(shop, "/" + conversation).andReturn().getResponse().getContentAsString(),
				"$.replyWindowEndsAt");
		assertThat(Instant.parse(ends)).isEqualTo(lastInbound.plus(24, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MILLIS));
	}

	// ───────────── mensagens ─────────────

	@Test
	void listsMessagesInOrderWithSeqAsTextAndPollsAfterTheLastOne() throws Exception {
		Shop shop = auto.shop();
		UUID conversation = say(shop, PHONE, "oi").conversationId();

		String all = fetch(shop, "/" + conversation + "/messages").andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].direction").value("INBOUND"))
				.andExpect(jsonPath("$.items[0].senderType").value("CONTACT"))
				.andExpect(jsonPath("$.items[0].seq").isString())
				.andExpect(jsonPath("$.items[0].senderUser").value(nullValue()))
				.andExpect(jsonPath("$.items[1].senderType").value("BOT"))
				.andReturn().getResponse().getContentAsString();
		List<String> ids = JsonPath.read(all, "$.items[*].id");
		assertThat(ids.size()).isGreaterThanOrEqualTo(2);

		say(shop, PHONE, "oi");
		fetch(shop, "/" + conversation + "/messages?after=" + ids.get(ids.size() - 1)).andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].direction").value("INBOUND"));
		fetch(shop, "/" + conversation + "/messages?limit=1").andExpect(jsonPath("$.items", hasSize(1)));
	}

	@Test
	void anAfterCursorFromAnotherConversationIsRejected() throws Exception {
		Shop shop = auto.shop();
		UUID one = say(shop, "+5511999990001", "oi").conversationId();
		UUID two = say(shop, "+5511999990002", "oi").conversationId();
		String foreign = one("SELECT id::text FROM messages WHERE conversation_id = ? LIMIT 1", two);

		fetch(shop, "/" + one + "/messages?after=" + foreign).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.message").value("Cursor de mensagens inválido"));
		fetch(shop, "/" + one + "/messages?limit=501").andExpect(status().isBadRequest());
	}

	// ───────────── enviar ─────────────

	@Test
	void sendingWhileTheBotIsInChargeTakesOverAndRecordsTheHandoff() throws Exception {
		Shop shop = auto.shop();
		UUID conversation = say(shop, PHONE, "oi").conversationId();
		String name = shop.session().user().getName();

		send(shop, "/" + conversation + "/messages", HttpMethodCall.POST, text("  Olá, sou eu  ")).andExpect(status().isOk())
				.andExpect(jsonPath("$.message.senderType").value("HUMAN"))
				.andExpect(jsonPath("$.message.content").value("Olá, sou eu"))
				.andExpect(jsonPath("$.message.senderUser.id").value(shop.session().user().getId().toString()))
				.andExpect(jsonPath("$.message.deliveryStatus").value("SENT"))
				.andExpect(jsonPath("$.conversation.mode").value("HUMAN"))
				.andExpect(jsonPath("$.conversation.assignedUser.id").value(shop.session().user().getId().toString()))
				.andExpect(jsonPath("$.conversation.handedOffAt").isString());

		var transcript = auto.transcript(conversation);
		assertThat(transcript).anySatisfy(m -> {
			assertThat(m.get("sender")).isEqualTo("SYSTEM");
			assertThat(m.get("content")).isEqualTo("Atendimento assumido por " + name);
		});
		assertThat(one("SELECT status::text || ':' || current_step FROM automation_executions WHERE conversation_id = ?",
				conversation)).isEqualTo("COMPLETED:HUMAN_HANDOFF");
		assertThat(one("SELECT reason::text FROM automation_events WHERE conversation_id = ? "
				+ "ORDER BY created_at DESC, id LIMIT 1", conversation)).isEqualTo("HANDOFF");
		// o bot cala depois que um atendente fala
		int before = auto.transcript(conversation).size();
		say(shop, PHONE, "olá?");
		assertThat(auto.transcript(conversation)).hasSize(before + 1);
	}

	@Test
	void sendingRejectsBlankOrTooLongText() throws Exception {
		Shop shop = auto.shop();
		UUID conversation = say(shop, PHONE, "oi").conversationId();

		send(shop, "/" + conversation + "/messages", HttpMethodCall.POST, text("   ")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("text"));
		send(shop, "/" + conversation + "/messages", HttpMethodCall.POST, text("x".repeat(1025)))
				.andExpect(status().isBadRequest());
		send(shop, "/" + conversation + "/messages", HttpMethodCall.POST, "{}").andExpect(status().isBadRequest());
	}

	@Test
	void sendingToAClosedConversationIsAConflict() throws Exception {
		Shop shop = auto.shop();
		UUID conversation = say(shop, PHONE, "oi").conversationId();
		say(shop, PHONE, "sair");

		send(shop, "/" + conversation + "/messages", HttpMethodCall.POST, text("oi")).andExpect(status().isConflict())
				.andExpect(jsonPath("$.error.message").value("A conversa está encerrada"));
	}

	@Test
	void whatsappRefusesFreeTextAfterTheWindowAndLeavesNoTrace() throws Exception {
		Shop shop = auto.shop();
		UUID whatsapp = auto.channel(shop.tenantId(), "WHATSAPP_CLOUD");
		UUID conversation = say(whatsapp, PHONE, "oi").conversationId();
		jdbc.update("UPDATE conversations SET last_inbound_at = now() - interval '25 hours' WHERE id = ?", conversation);
		int before = auto.transcript(conversation).size();

		send(shop, "/" + conversation + "/messages", HttpMethodCall.POST, text("oi")).andExpect(status().isConflict())
				.andExpect(jsonPath("$.error.code").value("WINDOW_CLOSED"));
		assertThat(auto.transcript(conversation)).hasSize(before);
		assertThat(one("SELECT mode::text FROM conversations WHERE id = ?", conversation)).isEqualTo("BOT");
	}

	// ───────────── modo e encerramento ─────────────

	@Test
	void takingOverAndHandingBackToTheBot() throws Exception {
		Shop shop = auto.shop();
		UUID conversation = say(shop, PHONE, "oi").conversationId();

		send(shop, "/" + conversation + "/mode", HttpMethodCall.PATCH, "{\"mode\":\"HUMAN\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.mode").value("HUMAN"))
				.andExpect(jsonPath("$.assignedUser.id").value(shop.session().user().getId().toString()));
		send(shop, "/" + conversation + "/mode", HttpMethodCall.PATCH, "{\"mode\":\"BOT\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.mode").value("BOT"));

		var transcript = auto.transcript(conversation);
		assertThat(transcript).anySatisfy(m -> assertThat(m.get("content")).isEqualTo("Conversa devolvida ao bot."));
		assertThat(transcript.get(transcript.size() - 1).get("sender")).isEqualTo("BOT");
		assertThat(one("SELECT count(*) FROM automation_executions WHERE conversation_id = ? AND status = 'ACTIVE'",
				conversation)).isEqualTo("1");
		send(shop, "/" + conversation + "/mode", HttpMethodCall.PATCH, "{\"mode\":\"NADA\"}")
				.andExpect(status().isBadRequest());
	}

	@Test
	void closingRecordsWhoDidIt() throws Exception {
		Shop shop = auto.shop();
		UUID conversation = say(shop, PHONE, "oi").conversationId();

		send(shop, "/" + conversation + "/close", HttpMethodCall.PATCH, "{}").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CLOSED")).andExpect(jsonPath("$.closedAt").isString());

		assertThat(auto.transcript(conversation)).anySatisfy(m -> assertThat(m.get("content"))
				.isEqualTo("Conversa encerrada por " + shop.session().user().getName() + "."));
		assertThat(one("SELECT status::text FROM automation_executions WHERE conversation_id = ?", conversation))
				.isEqualTo("CANCELLED");
		send(shop, "/" + conversation + "/mode", HttpMethodCall.PATCH, "{\"mode\":\"HUMAN\"}")
				.andExpect(status().isConflict());
	}

	private List<String> ids(ResultActions result) throws Exception {
		return ids(result.andReturn().getResponse().getContentAsString());
	}

	private List<String> ids(String body) {
		return JsonPath.read(body, "$.items[*].id");
	}

}
