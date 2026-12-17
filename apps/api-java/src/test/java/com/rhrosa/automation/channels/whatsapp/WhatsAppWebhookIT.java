package com.rhrosa.automation.channels.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.rhrosa.automation.channels.ChannelSecrets;
import com.rhrosa.automation.messaging.OutboundMessages;
import com.rhrosa.automation.support.GraphApiStub;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.support.PublicFixtures;
import com.rhrosa.automation.support.PublicFixtures.Psychologist;
import com.rhrosa.automation.tenant.Tenant;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Canal WhatsApp de ponta a ponta, sem rede externa: a Graph API é um servidor local (GraphApiStub). */
class WhatsAppWebhookIT extends PostgresIT {

	private static final String URL = "/api/v1/channels/whatsapp/webhook";
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final AtomicInteger SEQ = new AtomicInteger();

	@Autowired
	MockMvc mvc;
	@Autowired
	PublicFixtures fx;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	WhatsAppWebhookService webhook;
	@Autowired
	OutboundMessages outbound;

	@BeforeEach
	void clean() {
		GraphApiStub.reset();
		webhook.setStatusRetryDelayMs(0);
		outbound.setRetryDelaysMs(0, 0, 0);
	}

	// ───────────── apoio ─────────────

	private record Line(String phoneNumberId, UUID tenantId, UUID channelId, String company) {
	}

	/** Empresa com um número de WhatsApp. {@code token} nulo deixa o config sem token (usa o do ambiente). */
	private Line line(String token) throws Exception {
		Psychologist c = fx.company(Tenant.BusinessType.CLINIC, false);
		String phoneNumberId = "10" + (1_000_000_000_000L + SEQ.incrementAndGet() * 7_919L + (long) (Math.random() * 1e9));
		Map<String, Object> config = new java.util.LinkedHashMap<>();
		config.put("phoneNumberId", phoneNumberId);
		config.put("wabaId", "1");
		if (token != null) {
			config.put("accessTokenEnc", ChannelSecrets.encrypt(token, CHANNEL_SECRETS_KEY));
		}
		UUID channelId = UUID.randomUUID();
		jdbc.update("INSERT INTO channel_accounts (id, tenant_id, channel_type, external_id, config, updated_at) "
				+ "VALUES (?, ?, CAST('WHATSAPP_CLOUD' AS \"ChannelType\"), ?, CAST(? AS jsonb), now())", channelId,
				c.tenantId(), phoneNumberId, JSON.writeValueAsString(config));
		return new Line(phoneNumberId, c.tenantId(), channelId, c.name());
	}

	private Line line() throws Exception {
		return line("tenant-token");
	}

	private static String sign(String raw, String secret) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		return "sha256=" + HexFormat.of().formatHex(mac.doFinal(raw.getBytes(StandardCharsets.UTF_8)));
	}

	private MvcResult deliver(Object body, String signature) throws Exception {
		String raw = body instanceof String s ? s : JSON.writeValueAsString(body);
		var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(URL).contentType(MediaType.APPLICATION_JSON).content(raw);
		if (signature != null) {
			request.header("X-Hub-Signature-256", signature);
		}
		MvcResult result = mvc.perform(request).andReturn();
		webhook.drain();
		return result;
	}

	private MvcResult deliver(Object body) throws Exception {
		String raw = body instanceof String s ? s : JSON.writeValueAsString(body);
		return deliver(raw, sign(raw, WHATSAPP_APP_SECRET));
	}

	private static Map<String, Object> envelope(String phoneNumberId, Map<String, Object> value) {
		Map<String, Object> v = new java.util.LinkedHashMap<>();
		v.put("messaging_product", "whatsapp");
		v.put("metadata", Map.of("display_phone_number", "15550000000", "phone_number_id", phoneNumberId));
		v.putAll(value);
		return Map.of("object", "whatsapp_business_account",
				"entry", List.of(Map.of("id", "waba", "changes", List.of(Map.of("field", "messages", "value", v)))));
	}

	private static String ts() {
		return String.valueOf(System.currentTimeMillis() / 1000);
	}

	private static Map<String, Object> inbound(String phoneNumberId, String waId, Map<String, Object> message, String id) {
		Map<String, Object> m = new java.util.LinkedHashMap<>();
		m.put("from", waId);
		m.put("id", id != null ? id : "wamid.in." + SEQ.incrementAndGet() + "." + UUID.randomUUID());
		m.put("timestamp", ts());
		m.putAll(message);
		return envelope(phoneNumberId, Map.of("contacts", List.of(Map.of("profile", Map.of("name", "Maria"), "wa_id", waId)),
				"messages", List.of(m)));
	}

	private static Map<String, Object> text(String body) {
		return Map.of("type", "text", "text", Map.of("body", body));
	}

	private static Map<String, Object> statusUpdate(String phoneNumberId, String wamid, String status, String timestamp) {
		return envelope(phoneNumberId, Map.of("statuses", List.of(Map.of("id", wamid, "status", status, "timestamp", timestamp,
				"recipient_id", "5511999990000"))));
	}

	private UUID conversationOf(UUID channelId) {
		return jdbc.queryForObject("SELECT id FROM conversations WHERE channel_account_id = ?", UUID.class, channelId);
	}

	private Map<String, Object> lastBot(UUID conversationId) {
		return jdbc.queryForMap("SELECT content, delivery_status::text AS status, external_id, payload::text AS payload, "
				+ "message_type::text AS type FROM messages WHERE conversation_id = ? AND sender_type = 'BOT' ORDER BY seq DESC LIMIT 1",
				conversationId);
	}

	private int count(String where, Object... args) {
		return jdbc.queryForObject("SELECT count(*) FROM messages WHERE " + where, Integer.class, args);
	}

	// ───────────── verificação (GET) ─────────────

	@Test
	void theChallengeIsEchoedAsPlainTextWithTheRightVerifyToken() throws Exception {
		mvc.perform(get(URL).param("hub.mode", "subscribe").param("hub.verify_token", WHATSAPP_VERIFY_TOKEN)
				.param("hub.challenge", "1158201444")).andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN)).andExpect(content().string("1158201444"));
	}

	@Test
	void aWrongVerifyTokenOrModeIsRefused() throws Exception {
		mvc.perform(get(URL).param("hub.mode", "subscribe").param("hub.verify_token", "errado").param("hub.challenge", "1"))
				.andExpect(status().isForbidden());
		mvc.perform(get(URL).param("hub.mode", "unsubscribe").param("hub.verify_token", WHATSAPP_VERIFY_TOKEN).param("hub.challenge", "1"))
				.andExpect(status().isForbidden());
		mvc.perform(get(URL).param("hub.mode", "subscribe").param("hub.verify_token", WHATSAPP_VERIFY_TOKEN))
				.andExpect(status().isForbidden());
	}

	// ───────────── assinatura (POST) ─────────────

	@Test
	void anInvalidOrMissingSignatureProcessesNothing() throws Exception {
		Line l = line();
		String raw = JSON.writeValueAsString(inbound(l.phoneNumberId(), "5511988880001", text("oi"), null));
		assertThat(deliver(raw, sign(raw, "outro-segredo")).getResponse().getStatus()).isEqualTo(403);
		assertThat(deliver(raw, sign(raw.replace("oi", "ola"), WHATSAPP_APP_SECRET)).getResponse().getStatus()).isEqualTo(403);
		assertThat(deliver(raw, null).getResponse().getStatus()).isEqualTo(403);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM conversations WHERE channel_account_id = ?", Integer.class, l.channelId())).isZero();
		assertThat(GraphApiStub.calls()).isEmpty();
	}

	@Test
	void aValidSignatureIsAcceptedWith200() throws Exception {
		Line l = line();
		MvcResult r = deliver(inbound(l.phoneNumberId(), "5511988880002", text("oi"), null));
		assertThat(r.getResponse().getStatus()).isEqualTo(200);
		assertThat(r.getResponse().getContentAsString()).contains("\"received\":true");
	}

	@Test
	void aValidlySignedBodyThatIsNotJsonIsAcknowledgedAndIgnored() throws Exception {
		assertThat(deliver("isto não é json").getResponse().getStatus()).isEqualTo(200);
		assertThat(GraphApiStub.calls()).isEmpty();
	}

	// ───────────── mensagens ─────────────

	@Test
	void aTextGetsTheBotAnswerAndTheRightInteractivePostOnTheGraphApi() throws Exception {
		Line l = line();
		deliver(inbound(l.phoneNumberId(), "5511988880003", text("oi"), null));
		UUID conversation = conversationOf(l.channelId());
		assertThat(jdbc.queryForObject("SELECT c.phone FROM contacts c JOIN conversations v ON v.contact_id = c.id WHERE v.id = ?",
				String.class, conversation)).isEqualTo("+5511988880003");
		Map<String, Object> bot = lastBot(conversation);
		assertThat(JSON.readTree((String) bot.get("payload")).get("text").asString())
				.isEqualTo("Olá! Seja bem-vindo à " + l.company() + ". Como posso ajudar?");
		assertThat(bot.get("status")).isEqualTo("SENT");
		assertThat(bot.get("external_id")).isEqualTo(GraphApiStub.lastWamid());

		assertThat(GraphApiStub.calls()).hasSize(1);
		var call = GraphApiStub.calls().get(0);
		assertThat(call.path()).isEqualTo("/v23.0/" + l.phoneNumberId() + "/messages");
		assertThat(call.authorization()).isEqualTo("Bearer tenant-token");
		assertThat(call.body().get("type").asString()).isEqualTo("interactive");
		assertThat(call.body().get("to").asString()).isEqualTo("5511988880003");
	}

	@Test
	void aButtonOrListChoiceBecomesAnOptionAndAdvancesTheFlow() throws Exception {
		Line l = line();
		String waId = "5511988880004";
		deliver(inbound(l.phoneNumberId(), waId, text("oi"), null));
		UUID conversation = conversationOf(l.channelId());
		JsonNode menu = JSON.readTree((String) lastBot(conversation).get("payload"));
		JsonNode options = menu.has("buttons") ? menu.get("buttons") : menu.get("items");
		JsonNode schedule = null;
		for (JsonNode option : options) {
			if ("Agendar consulta".equals(option.get("title").asString())) {
				schedule = option;
			}
		}
		assertThat(schedule).as("o menu oferece Agendar consulta").isNotNull();
		String replyType = menu.has("buttons") ? "button_reply" : "list_reply";

		deliver(inbound(l.phoneNumberId(), waId, Map.of("type", "interactive", "interactive", Map.of("type", replyType,
				replyType, Map.of("id", schedule.get("id").asString(), "title", "Agendar consulta"))), null));

		assertThat(jdbc.queryForObject("SELECT content FROM messages WHERE conversation_id = ? AND message_type = 'OPTION_REPLY'",
				String.class, conversation)).isEqualTo("Agendar consulta");
		assertThat(count("conversation_id = ? AND sender_type = 'BOT'", conversation)).isEqualTo(2);
		assertThat(GraphApiStub.calls().get(GraphApiStub.calls().size() - 1).body().get("type").asString()).isEqualTo("interactive");
	}

	@Test
	void aTemplateQuickReplyButtonArrivesAsText() throws Exception {
		Line l = line();
		deliver(inbound(l.phoneNumberId(), "5511988880005", Map.of("type", "button", "button", Map.of("text", "atendente", "payload", "HUMAN")), null));
		assertThat(jdbc.queryForObject("SELECT mode::text FROM conversations WHERE id = ?", String.class, conversationOf(l.channelId())))
				.isEqualTo("HUMAN");
	}

	@Test
	void mediaStoresTheReferenceAndGetsThePlainTextNotice() throws Exception {
		Line l = line();
		deliver(inbound(l.phoneNumberId(), "5511988880006", Map.of("type", "audio",
				"audio", Map.of("id", "media-123", "mime_type", "audio/ogg; codecs=opus", "voice", true)), null));
		UUID conversation = conversationOf(l.channelId());
		JsonNode payload = JSON.readTree(jdbc.queryForObject("SELECT payload::text FROM messages WHERE conversation_id = ? AND message_type = 'MEDIA'",
				String.class, conversation));
		assertThat(payload.get("kind").asString()).isEqualTo("media");
		assertThat(payload.get("mediaType").asString()).isEqualTo("audio");
		assertThat(payload.get("mediaId").asString()).isEqualTo("media-123");
		assertThat((String) lastBot(conversation).get("content")).startsWith("Ainda não consigo ouvir áudios");
		assertThat(GraphApiStub.calls().get(0).body().get("type").asString()).isEqualTo("text");
		assertThat(GraphApiStub.calls().get(0).body().get("text").get("preview_url").asBoolean()).isFalse();
	}

	@Test
	void aRedeliveredWamidIsIgnored() throws Exception {
		Line l = line();
		Map<String, Object> body = inbound(l.phoneNumberId(), "5511988880007", text("oi"), "wamid.repetido." + UUID.randomUUID());
		deliver(body);
		deliver(body);
		UUID conversation = conversationOf(l.channelId());
		assertThat(count("conversation_id = ? AND sender_type = 'CONTACT'", conversation)).isEqualTo(1);
		assertThat(count("conversation_id = ? AND sender_type = 'BOT'", conversation)).isEqualTo(1);
		assertThat(GraphApiStub.calls()).hasSize(1);
	}

	@Test
	void aPhoneNumberWithoutAnActiveChannelIsIgnored() throws Exception {
		assertThat(deliver(inbound("999000999000999", "5511988880008", text("oi"), null)).getResponse().getStatus()).isEqualTo(200);
		Line l = line();
		jdbc.update("UPDATE channel_accounts SET active = false WHERE id = ?", l.channelId());
		assertThat(deliver(inbound(l.phoneNumberId(), "5511988880018", text("oi"), null)).getResponse().getStatus()).isEqualTo(200);
		assertThat(GraphApiStub.calls()).isEmpty();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM conversations WHERE channel_account_id = ?", Integer.class, l.channelId())).isZero();
	}

	@Test
	void withoutATokenInTheConfigTheEnvironmentTokenIsUsedOutsideProduction() throws Exception {
		Line l = line(null);
		deliver(inbound(l.phoneNumberId(), "5511988880009", text("oi"), null));
		assertThat(GraphApiStub.calls().get(0).authorization()).isEqualTo("Bearer " + WHATSAPP_ACCESS_TOKEN);
	}

	@Test
	void oneBadEventDoesNotStopTheRestOfTheBatch() throws Exception {
		Line l = line();
		Map<String, Object> good = Map.of("from", "5511988880019", "id", "wamid.in.lote." + UUID.randomUUID(), "timestamp", ts(),
				"type", "text", "text", Map.of("body", "oi"));
		Map<String, Object> noFrom = Map.of("id", "wamid.in.semfrom." + UUID.randomUUID(), "timestamp", ts(), "type", "text",
				"text", Map.of("body", "oi"));
		deliver(envelope(l.phoneNumberId(), Map.of("messages", List.of(noFrom, good))));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM conversations WHERE channel_account_id = ?", Integer.class, l.channelId())).isEqualTo(1);
	}

	// ───────────── envio: falhas ─────────────

	@Test
	void aTemporaryErrorIsRetriedAndEndsSent() throws Exception {
		GraphApiStub.enqueueError(500, 1);
		GraphApiStub.enqueueError(429, 130429);
		Line l = line();
		deliver(inbound(l.phoneNumberId(), "5511988880010", text("oi"), null));
		assertThat(GraphApiStub.calls()).hasSize(3);
		assertThat(lastBot(conversationOf(l.channelId())).get("status")).isEqualTo("SENT");
	}

	@Test
	void aPermanentErrorIsNotRetriedAndEndsFailed() throws Exception {
		GraphApiStub.enqueueError(400, 131030);
		Line l = line();
		deliver(inbound(l.phoneNumberId(), "5511988880011", text("oi"), null));
		assertThat(GraphApiStub.calls()).hasSize(1);
		assertThat(lastBot(conversationOf(l.channelId())).get("status")).isEqualTo("FAILED");
	}

	@Test
	void repeatedTemporaryErrorsExhaustTheAttemptsAndEndFailed() throws Exception {
		for (int i = 0; i < 4; i++) {
			GraphApiStub.enqueueDrop();
		}
		Line l = line();
		deliver(inbound(l.phoneNumberId(), "5511988880012", text("oi"), null));
		assertThat(GraphApiStub.calls()).hasSize(4);
		assertThat(lastBot(conversationOf(l.channelId())).get("status")).isEqualTo("FAILED");
	}

	// ───────────── status e consumo ─────────────

	private record Sent(Line line, UUID messageId, String wamid) {
	}

	/** Conversa com uma resposta do bot já enviada; devolve o wamid dela. */
	private Sent withSentReply(String waId) throws Exception {
		Line l = line();
		deliver(inbound(l.phoneNumberId(), waId, text("oi"), null));
		UUID message = jdbc.queryForObject("SELECT id FROM messages WHERE conversation_id = ? AND sender_type = 'BOT'", UUID.class,
				conversationOf(l.channelId()));
		return new Sent(l, message, jdbc.queryForObject("SELECT external_id FROM messages WHERE id = ?", String.class, message));
	}

	private String statusOf(UUID messageId) {
		return jdbc.queryForObject("SELECT delivery_status::text FROM messages WHERE id = ?", String.class, messageId);
	}

	private List<Map<String, Object>> usage(UUID channelId) {
		return jdbc.queryForList("SELECT trim(period) AS period, category::text AS category, delivered_count, free_count, "
				+ "estimated_cost_cents FROM usage_counters WHERE channel_account_id = ?", channelId);
	}

	private static String at(int year, int month, int day, int hour, int minute) {
		return String.valueOf(LocalDateTime.of(year, month, day, hour, minute).toEpochSecond(ZoneOffset.UTC));
	}

	@Test
	void deliveredCountsOnceReadDoesNotRegressAndALateDeliveredDoesNotComeBack() throws Exception {
		Sent s = withSentReply("5511988880020");
		String at = at(2026, 12, 15, 15, 0); // 15/12/2026 12:00 em São Paulo
		deliver(statusUpdate(s.line().phoneNumberId(), s.wamid(), "sent", at));
		assertThat(statusOf(s.messageId())).isEqualTo("SENT");
		deliver(statusUpdate(s.line().phoneNumberId(), s.wamid(), "delivered", at));
		assertThat(statusOf(s.messageId())).isEqualTo("DELIVERED");
		assertThat(jdbc.queryForObject("SELECT billable_category::text FROM messages WHERE id = ?", String.class, s.messageId()))
				.isEqualTo("SERVICE");
		deliver(statusUpdate(s.line().phoneNumberId(), s.wamid(), "delivered", at)); // reentrega
		deliver(statusUpdate(s.line().phoneNumberId(), s.wamid(), "read", at));
		assertThat(statusOf(s.messageId())).isEqualTo("READ");
		deliver(statusUpdate(s.line().phoneNumberId(), s.wamid(), "delivered", at)); // atrasado
		assertThat(statusOf(s.messageId())).isEqualTo("READ");

		List<Map<String, Object>> usage = usage(s.line().channelId());
		assertThat(usage).hasSize(1);
		assertThat(usage.get(0)).containsEntry("period", "2026-12").containsEntry("category", "SERVICE")
				.containsEntry("delivered_count", 1).containsEntry("free_count", 1).containsEntry("estimated_cost_cents", 0);
	}

	@Test
	void readWithoutAPriorDeliveredAlsoCountsAsDelivery() throws Exception {
		Sent s = withSentReply("5511988880021");
		deliver(statusUpdate(s.line().phoneNumberId(), s.wamid(), "read", ts()));
		assertThat(statusOf(s.messageId())).isEqualTo("READ");
		assertThat(usage(s.line().channelId()).get(0)).containsEntry("delivered_count", 1);
	}

	@Test
	void failedMarksFailedAndDoesNotCount() throws Exception {
		Sent s = withSentReply("5511988880022");
		deliver(envelope(s.line().phoneNumberId(), Map.of("statuses", List.of(Map.of("id", s.wamid(), "status", "failed", "timestamp", ts(),
				"recipient_id", "5511988880022", "errors", List.of(Map.of("code", 131047, "title", "Re-engagement message")))))));
		assertThat(statusOf(s.messageId())).isEqualTo("FAILED");
		assertThat(usage(s.line().channelId())).isEmpty();
	}

	@Test
	void theMonthFollowsTheCompanyTimezone() throws Exception {
		Sent s = withSentReply("5511988880023");
		// 01/01/2027 01:30 UTC = 31/12/2026 22:30 em São Paulo
		deliver(statusUpdate(s.line().phoneNumberId(), s.wamid(), "delivered", at(2027, 1, 1, 1, 30)));
		assertThat(usage(s.line().channelId()).get(0)).containsEntry("period", "2026-12");
	}

	@Test
	void above1000ADeliveryEstimatesThirtyFiveTenthsOfACentOverTheRunningTotal() throws Exception {
		Sent s = withSentReply("5511988880024");
		jdbc.update("INSERT INTO usage_counters (tenant_id, channel_account_id, period, category, delivered_count, free_count, "
				+ "estimated_cost_cents, updated_at) VALUES (?, ?, '2026-12', CAST('SERVICE' AS \"BillableCategory\"), 1000, 1000, 0, now())",
				s.line().tenantId(), s.line().channelId());
		deliver(statusUpdate(s.line().phoneNumberId(), s.wamid(), "delivered", at(2026, 12, 15, 15, 0)));
		assertThat(usage(s.line().channelId()).get(0)).containsEntry("delivered_count", 1001).containsEntry("free_count", 1000)
				.containsEntry("estimated_cost_cents", 4);
	}

	@Test
	void aStatusForAnUnknownMessageIsIgnored() throws Exception {
		Line l = line();
		assertThat(deliver(statusUpdate(l.phoneNumberId(), "wamid.nao-existe", "delivered", ts())).getResponse().getStatus()).isEqualTo(200);
		assertThat(usage(l.channelId())).isEmpty();
	}

	@Test
	void aStatusNeverTouchesAnotherCompanysMessage() throws Exception {
		Sent a = withSentReply("5511988880025");
		Line other = line();
		// a empresa B recebe o status com o wamid da empresa A: não pode mexer na mensagem dela
		deliver(statusUpdate(other.phoneNumberId(), a.wamid(), "delivered", ts()));
		assertThat(statusOf(a.messageId())).isEqualTo("SENT");
		assertThat(usage(a.line().channelId())).isEmpty();
		assertThat(usage(other.channelId())).isEmpty();
	}

	@Test
	void concurrentDeliveriesOfDifferentMessagesAllCount() throws Exception {
		Line l = line();
		int n = 6;
		String[] wamids = new String[n];
		for (int i = 0; i < n; i++) {
			deliver(inbound(l.phoneNumberId(), "55119888801" + (30 + i), text("oi"), null));
			wamids[i] = jdbc.queryForObject("SELECT external_id FROM messages WHERE external_id = ?", String.class, GraphApiStub.lastWamid());
		}
		var pool = java.util.concurrent.Executors.newFixedThreadPool(n);
		try {
			List<java.util.concurrent.Future<MvcResult>> futures = new java.util.ArrayList<>();
			for (String wamid : wamids) {
				futures.add(pool.submit(() -> deliver(statusUpdate(l.phoneNumberId(), wamid, "delivered", ts()))));
			}
			for (var f : futures) {
				assertThat(f.get().getResponse().getStatus()).isEqualTo(200);
			}
		}
		finally {
			pool.shutdown();
		}
		webhook.drain();
		assertThat(usage(l.channelId()).get(0)).containsEntry("delivered_count", n);
	}
}
