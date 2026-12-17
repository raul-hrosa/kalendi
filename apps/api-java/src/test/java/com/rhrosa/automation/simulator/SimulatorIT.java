package com.rhrosa.automation.simulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.support.PublicFixtures;
import com.rhrosa.automation.support.PublicFixtures.Psychologist;
import com.rhrosa.automation.tenant.Tenant;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SimulatorIT extends PostgresIT {

	private static final String BASE = "/api/v1/simulator";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Autowired
	MockMvc mvc;
	@Autowired
	PublicFixtures fx;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	PasswordEncoder encoder;
	@Autowired
	SimulatorService simulator;

	@BeforeEach
	void clean() {
		jdbc.update("DELETE FROM rate_limits");
		simulator.cursorLookback(Duration.ZERO);
	}

	private Psychologist clinic() {
		return fx.company(Tenant.BusinessType.CLINIC, false);
	}

	private static String ip() {
		return "10." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250);
	}

	private JsonNode body(MvcResult r) throws Exception {
		return JSON.readTree(r.getResponse().getContentAsString());
	}

	private MockHttpServletRequestBuilder from(MockHttpServletRequestBuilder req, String ip) {
		return req.with(r -> {
			r.setRemoteAddr(ip);
			return r;
		});
	}

	private MockHttpServletRequestBuilder sessionRequest(String slug, String json, String ip) {
		return from(post(BASE + "/" + slug + "/sessions").contentType(MediaType.APPLICATION_JSON).content(json), ip);
	}

	private record Session(String token, String conversationId, String name, String phone) {
	}

	private Session startSession(String slug, String json) throws Exception {
		JsonNode b = body(mvc.perform(sessionRequest(slug, json, ip())).andExpect(status().isCreated()).andReturn());
		return new Session(b.get("sessionToken").asString(), b.get("conversationId").isNull() ? null : b.get("conversationId").asString(),
				b.get("contact").get("name").asString(), b.get("contact").get("phone").asString());
	}

	private Session startSession(String slug) throws Exception {
		return startSession(slug, "{\"name\":\"Ana\"}");
	}

	private MockHttpServletRequestBuilder send(String token, String json, String ip) {
		return from(post(BASE + "/session/messages").header("Authorization", "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON).content(json), ip);
	}

	private MockHttpServletRequestBuilder send(String token, String json) {
		return send(token, json, ip());
	}

	private static String text(String t) {
		return "{\"kind\":\"text\",\"text\":\"" + t + "\"}";
	}

	private JsonNode fetch(String token, String after) throws Exception {
		MockHttpServletRequestBuilder req = get(BASE + "/session/messages").header("Authorization", "Bearer " + token);
		if (after != null) {
			req.param("after", after);
		}
		return body(mvc.perform(req).andExpect(status().isOk()).andReturn());
	}

	private static List<JsonNode> list(JsonNode messages) {
		List<JsonNode> out = new ArrayList<>();
		messages.get("messages").forEach(out::add);
		return out;
	}

	/** Polling curto, como o navegador faz, até {@code done} aceitar as mensagens recebidas. */
	private JsonNode pollUntil(String token, Predicate<List<JsonNode>> done, String after) throws Exception {
		JsonNode[] last = new JsonNode[1];
		await().atMost(Duration.ofSeconds(8)).pollInterval(Duration.ofMillis(50)).until(() -> {
			last[0] = fetch(token, after);
			return done.test(list(last[0]));
		});
		return last[0];
	}

	private static boolean hasBotReply(List<JsonNode> messages) {
		return messages.stream().anyMatch(m -> "OUTBOUND".equals(m.get("direction").asString()) && "BOT".equals(m.get("senderType").asString()));
	}

	// ───────────── dados públicos ─────────────

	@Test
	void showsNameBusinessTypeAndWhetherACodeIsRequired() throws Exception {
		Psychologist c = clinic();
		mvc.perform(get(BASE + "/" + c.slug())).andExpect(status().isOk()).andExpect(jsonPath("$.name").value(c.name()))
				.andExpect(jsonPath("$.businessType").value("CLINIC")).andExpect(jsonPath("$.requiresAccessCode").value(false));
	}

	@Test
	void theSame404ForUnknownSuspendedAndDisabledSimulator() throws Exception {
		Psychologist suspended = clinic();
		jdbc.update("UPDATE tenants SET status = 'SUSPENDED' WHERE id = ?", suspended.tenantId());
		Psychologist disabled = clinic();
		jdbc.update("UPDATE tenant_settings SET simulator_enabled = false WHERE tenant_id = ?", disabled.tenantId());

		for (String slug : List.of("nao-existe-xyz", suspended.slug(), disabled.slug())) {
			for (MvcResult r : List.of(mvc.perform(get(BASE + "/" + slug)).andExpect(status().isNotFound()).andReturn(),
					mvc.perform(sessionRequest(slug, "{\"name\":\"Ana\"}", ip())).andExpect(status().isNotFound()).andReturn())) {
				JsonNode error = body(r).get("error");
				assertThat(error.get("code").asString()).isEqualTo("NOT_FOUND");
				assertThat(error.get("message").asString()).isEqualTo("Simulador não encontrado");
			}
		}
	}

	// ───────────── sessão ─────────────

	@Test
	void generatesAFictionalPhoneAndStoresTheContactWithTheTrimmedName() throws Exception {
		Psychologist c = clinic();
		Session s = startSession(c.slug(), "{\"name\":\"  Ana Lima \",\"phone\":\"\"}");
		assertThat(s.name()).isEqualTo("Ana Lima");
		assertThat(s.phone()).matches("^\\+55119\\d{8}$");
		assertThat(s.conversationId()).isNull();
		assertThat(jdbc.queryForMap("SELECT name, phone FROM contacts WHERE tenant_id = ?", c.tenantId())).containsEntry("name", "Ana Lima")
				.containsEntry("phone", s.phone());
	}

	@Test
	void normalizesTheGivenPhoneAndUpdatesTheNameOfAnExistingContact() throws Exception {
		Psychologist c = clinic();
		startSession(c.slug(), "{\"name\":\"Ana\",\"phone\":\"(11) 98888-7777\"}");
		Session again = startSession(c.slug(), "{\"name\":\"Ana Souza\",\"phone\":\"+55 11 98888-7777\"}");
		assertThat(again.phone()).isEqualTo("+5511988887777");
		assertThat(again.name()).isEqualTo("Ana Souza");
		assertThat(jdbc.queryForList("SELECT name FROM contacts WHERE tenant_id = ?", String.class, c.tenantId())).containsExactly("Ana Souza");
	}

	@Test
	void refusesAnInvalidPhoneAndABlankName() throws Exception {
		Psychologist c = clinic();
		mvc.perform(sessionRequest(c.slug(), "{\"name\":\"Ana\",\"phone\":\"123\"}", ip())).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED")).andExpect(jsonPath("$.error.details[0].path").value("phone"));
		mvc.perform(sessionRequest(c.slug(), "{\"name\":\" \"}", ip())).andExpect(status().isBadRequest());
		mvc.perform(sessionRequest(c.slug(), "{}", ip())).andExpect(status().isBadRequest());
	}

	@Test
	void requiresTheAccessCodeWhenConfigured() throws Exception {
		Psychologist c = clinic();
		jdbc.update("UPDATE tenant_settings SET simulator_access_code_hash = ? WHERE tenant_id = ?", encoder.encode("demo-123"), c.tenantId());
		mvc.perform(get(BASE + "/" + c.slug())).andExpect(jsonPath("$.requiresAccessCode").value(true));

		for (String json : List.of("{\"name\":\"Ana\"}", "{\"name\":\"Ana\",\"accessCode\":\"\"}", "{\"name\":\"Ana\",\"accessCode\":\"errado\"}")) {
			mvc.perform(sessionRequest(c.slug(), json, ip())).andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
		}
		startSession(c.slug(), "{\"name\":\"Ana\",\"accessCode\":\"demo-123\"}");
	}

	// ───────────── conversa ─────────────

	@Test
	void sendsReceivesTheBotReplyByPollingAndAdvancesWithTheCursor() throws Exception {
		Psychologist c = clinic();
		Session s = startSession(c.slug());

		JsonNode sent = body(mvc.perform(send(s.token(), text("oi"))).andExpect(status().isAccepted()).andReturn());
		String messageId = sent.get("messageId").asString();
		assertThat(messageId).isNotBlank();

		JsonNode first = pollUntil(s.token(), SimulatorIT::hasBotReply, null);
		assertThat(first.get("conversation").get("status").asString()).isEqualTo("OPEN");
		assertThat(first.get("conversation").get("mode").asString()).isEqualTo("BOT");
		JsonNode mine = list(first).get(0);
		assertThat(mine.get("id").asString()).isEqualTo(messageId);
		assertThat(mine.get("direction").asString()).isEqualTo("INBOUND");
		assertThat(mine.get("senderType").asString()).isEqualTo("CONTACT");
		assertThat(mine.get("content").asString()).isEqualTo("oi");
		assertThat(mine.get("seq").isNumber()).isTrue();

		JsonNode welcome = list(first).stream().filter(m -> "BOT".equals(m.get("senderType").asString())).findFirst().orElseThrow();
		assertThat(welcome.get("content").get("type").asString()).isEqualTo("buttons");
		assertThat(welcome.get("content").get("text").asString()).isEqualTo("Olá! Seja bem-vindo à " + c.name() + ". Como posso ajudar?");

		JsonNode last = list(first).get(list(first).size() - 1);
		assertThat(list(fetch(s.token(), last.get("id").asString()))).isEmpty();

		JsonNode option = null;
		for (JsonNode b : welcome.get("content").get("buttons")) {
			if ("Agendar consulta".equals(b.get("title").asString())) {
				option = b;
			}
		}
		assertThat(option).as("botão Agendar consulta").isNotNull();
		mvc.perform(send(s.token(), "{\"kind\":\"option\",\"optionId\":\"" + option.get("id").asString() + "\",\"title\":\"Agendar consulta\"}"))
				.andExpect(status().isAccepted());

		JsonNode next = pollUntil(s.token(), SimulatorIT::hasBotReply, last.get("id").asString());
		long cursorSeq = last.get("seq").asLong();
		assertThat(list(next)).allMatch(m -> m.get("seq").asLong() > cursorSeq);
		assertThat(list(next).get(0).get("senderType").asString()).isEqualTo("CONTACT");
		assertThat(list(next).get(0).get("content").asString()).isEqualTo("Agendar consulta");
		assertThat(list(next).stream().filter(m -> "BOT".equals(m.get("senderType").asString())).findFirst().orElseThrow().get("content")
				.get("type").asString()).isEqualTo("list");
	}

	@Test
	void withALookbackTheCursorResendsRecentMessagesAndTheClientDeduplicates() throws Exception {
		simulator.cursorLookback(Duration.ofSeconds(30));
		Psychologist c = clinic();
		Session s = startSession(c.slug());
		mvc.perform(send(s.token(), text("oi"))).andExpect(status().isAccepted());
		JsonNode first = pollUntil(s.token(), SimulatorIT::hasBotReply, null);
		List<JsonNode> all = list(first);
		JsonNode again = fetch(s.token(), all.get(all.size() - 1).get("id").asString());
		assertThat(list(again).stream().map(m -> m.get("id").asString()).toList())
				.isEqualTo(all.subList(0, all.size() - 1).stream().map(m -> m.get("id").asString()).toList());
	}

	@Test
	void validatesTheSentMessageAndTheCursor() throws Exception {
		Psychologist c = clinic();
		Session s = startSession(c.slug());
		mvc.perform(send(s.token(), text("   "))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
		mvc.perform(send(s.token(), "{\"kind\":\"voz\"}")).andExpect(status().isBadRequest());
		mvc.perform(send(s.token(), "{\"kind\":\"option\",\"optionId\":\"\",\"title\":\"x\"}")).andExpect(status().isBadRequest());
		mvc.perform(send(s.token(), "{\"kind\":\"option\",\"optionId\":\"a\",\"title\":\"" + "t".repeat(25) + "\"}")).andExpect(status().isBadRequest());
		mvc.perform(get(BASE + "/session/messages").param("after", "nao-e-uuid").header("Authorization", "Bearer " + s.token()))
				.andExpect(status().isBadRequest());
	}

	@Test
	void restartClosesTheConversationAndTheNextMessageOpensAnother() throws Exception {
		Psychologist c = clinic();
		Session s = startSession(c.slug());
		mvc.perform(send(s.token(), text("oi"))).andExpect(status().isAccepted());
		JsonNode first = pollUntil(s.token(), SimulatorIT::hasBotReply, null);
		String firstId = first.get("conversation").get("id").asString();
		List<JsonNode> all = list(first);
		String cursor = all.get(all.size() - 1).get("id").asString();

		mvc.perform(post(BASE + "/session/restart").header("Authorization", "Bearer " + s.token())).andExpect(status().isNoContent());
		JsonNode closed = fetch(s.token(), cursor);
		assertThat(closed.get("conversation").get("id").asString()).isEqualTo(firstId);
		assertThat(closed.get("conversation").get("status").asString()).isEqualTo("CLOSED");
		// A anotação SYSTEM fica só no painel; o visitante vê o status CLOSED.
		assertThat(list(closed)).isEmpty();

		// Reiniciar sem conversa aberta não faz nada.
		mvc.perform(post(BASE + "/session/restart").header("Authorization", "Bearer " + s.token())).andExpect(status().isNoContent());

		mvc.perform(send(s.token(), text("olá de novo"))).andExpect(status().isAccepted());
		JsonNode reopened = pollUntil(s.token(), SimulatorIT::hasBotReply, cursor);
		assertThat(reopened.get("conversation").get("status").asString()).isEqualTo("OPEN");
		assertThat(reopened.get("conversation").get("id").asString()).isNotEqualTo(firstId);

		// Sessão nova do mesmo telefone encontra a conversa aberta.
		Session resumed = startSession(c.slug(), "{\"name\":\"Ana\",\"phone\":\"" + s.phone() + "\"}");
		assertThat(resumed.conversationId()).isEqualTo(reopened.get("conversation").get("id").asString());
	}

	// ───────────── token ─────────────

	private String sign(String secret, String audience, Map<String, Object> claims) throws Exception {
		JWTClaimsSet.Builder b = new JWTClaimsSet.Builder().audience(audience).expirationTime(new Date(System.currentTimeMillis() + 3_600_000));
		claims.forEach(b::claim);
		SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), b.build());
		jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
		return jwt.serialize();
	}

	@Test
	void requiresAValidTokenWithTheSimulatorAudienceAndSecret() throws Exception {
		Psychologist c = clinic();
		Session s = startSession(c.slug());
		UUID contactId = jdbc.queryForObject("SELECT id FROM contacts WHERE tenant_id = ?", UUID.class, c.tenantId());
		UUID channelId = jdbc.queryForObject("SELECT id FROM channel_accounts WHERE tenant_id = ?", UUID.class, c.tenantId());
		Map<String, Object> claims = Map.of("tenantId", c.tenantId().toString(), "contactId", contactId.toString(), "channelAccountId",
				channelId.toString(), "phone", s.phone());

		List<String> tokens = new ArrayList<>(List.of("nao-e-jwt", sign(PostgresIT.SIMULATOR_SECRET.substring("app.simulator-jwt-secret=".length()), "admin", claims),
				sign("x".repeat(40), "simulator", claims), s.token() + "x"));
		mvc.perform(get(BASE + "/session/messages")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
		for (String token : tokens) {
			mvc.perform(get(BASE + "/session/messages").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized())
					.andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
		}
		// O mesmo conteúdo, assinado de verdade, vale.
		String good = sign(PostgresIT.SIMULATOR_SECRET.substring("app.simulator-jwt-secret=".length()), "simulator", claims);
		mvc.perform(get(BASE + "/session/messages").header("Authorization", "Bearer " + good)).andExpect(status().isOk());
	}

	@Test
	void aPanelTokenNeverOpensTheSimulator() throws Exception {
		Psychologist c = clinic();
		startSession(c.slug());
		String panel = fx.panelToken(c.tenantId());
		mvc.perform(get(BASE + "/session/messages").header("Authorization", "Bearer " + panel)).andExpect(status().isUnauthorized());
	}

	@Test
	void aTokenFromOneCompanyDoesNotSeeTheConversationOfAnother() throws Exception {
		Psychologist a = clinic();
		Psychologist b = clinic();
		Session sa = startSession(a.slug(), "{\"name\":\"Ana\",\"phone\":\"+5511977770000\"}");
		Session sb = startSession(b.slug(), "{\"name\":\"Bia\",\"phone\":\"+5511977770000\"}");
		mvc.perform(send(sb.token(), text("segredo da B"))).andExpect(status().isAccepted());
		JsonNode fromB = pollUntil(sb.token(), SimulatorIT::hasBotReply, null);

		// O cursor de outra empresa é ignorado: A só vê a própria conversa (vazia).
		JsonNode leaked = fetch(sa.token(), list(fromB).get(0).get("id").asString());
		assertThat(leaked.get("conversation").isNull()).isTrue();
		assertThat(list(leaked)).isEmpty();

		mvc.perform(send(sa.token(), text("oi da A"))).andExpect(status().isAccepted());
		JsonNode fromA = pollUntil(sa.token(), SimulatorIT::hasBotReply, list(fromB).get(0).get("id").asString());
		assertThat(fromA.get("conversation").get("id").asString()).isNotEqualTo(fromB.get("conversation").get("id").asString());
		assertThat(list(fromA).stream().map(m -> m.get("content").toString()).toList()).noneMatch(t -> t.contains("segredo da B"));
		assertThat(jdbc.queryForList("SELECT content FROM messages WHERE tenant_id = ?", String.class, a.tenantId())).doesNotContain("segredo da B");
	}

	@Test
	void turningTheSimulatorOffInvalidatesOpenSessions() throws Exception {
		Psychologist c = clinic();
		Session s = startSession(c.slug());
		fetch(s.token(), null);
		jdbc.update("UPDATE tenant_settings SET simulator_enabled = false WHERE tenant_id = ?", c.tenantId());
		mvc.perform(get(BASE + "/session/messages").header("Authorization", "Bearer " + s.token())).andExpect(status().isUnauthorized());
	}

	// ───────────── limites ─────────────

	@Test
	void limitsSessionsPerIpAt10PerHour() throws Exception {
		Psychologist c = clinic();
		String ip = ip();
		for (int i = 0; i < 10; i++) {
			mvc.perform(sessionRequest(c.slug(), "{\"name\":\"Ana\"}", ip)).andExpect(status().isCreated());
		}
		mvc.perform(sessionRequest(c.slug(), "{\"name\":\"Ana\"}", ip)).andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.error.code").value("RATE_LIMITED")).andExpect(jsonPath("$.error.details.retryAfterSeconds").isNumber());
	}

	@Test
	void limitsMessagesPerIpAt30PerMinuteAndPerCompanyAt600() throws Exception {
		Psychologist c = clinic();
		Session s = startSession(c.slug());
		String ip = ip();
		for (int i = 1; i <= 30; i++) {
			mvc.perform(send(s.token(), text("m" + i), ip)).andExpect(status().isAccepted());
		}
		mvc.perform(send(s.token(), text("m31"), ip)).andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.error.code").value("RATE_LIMITED"));

		jdbc.update("DELETE FROM rate_limits");
		jdbc.update("INSERT INTO rate_limits (key, hits, window_ends_at) VALUES (?, 600, now() + interval '1 minute')", "messages:tenant:" + c.tenantId());
		mvc.perform(send(s.token(), text("depois do limite"), ip())).andExpect(status().isTooManyRequests());

		// Mensagens recusadas não são gravadas.
		List<String> stored = jdbc.queryForList("SELECT content FROM messages WHERE tenant_id = ? AND direction = 'INBOUND'", String.class, c.tenantId());
		assertThat(stored).doesNotContain("m31", "depois do limite").contains("m1", "m30");
	}
}
