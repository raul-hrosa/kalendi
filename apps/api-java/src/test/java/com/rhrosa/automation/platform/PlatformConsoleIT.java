package com.rhrosa.automation.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.rhrosa.automation.auth.TokenService;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.support.PublicFixtures;
import com.rhrosa.automation.support.PublicFixtures.Psychologist;
import com.rhrosa.automation.tenant.Tenant;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Visão geral, plano, consumo, configurações e criação de empresas no console. */
class PlatformConsoleIT extends PostgresIT {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String BASE = "/api/v1/platform";

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures auth;
	@Autowired
	PublicFixtures fx;
	@Autowired
	TokenService tokens;
	@Autowired
	JdbcTemplate jdbc;

	String operator;
	Psychologist company;

	@BeforeEach
	void setUp() {
		User op = auth.user();
		auth.makePlatformAdmin(op);
		operator = "Bearer " + tokens.sign(op.getId(), null).token();
		company = fx.company(Tenant.BusinessType.CLINIC, false);
	}

	private MockHttpServletRequestBuilder op(MockHttpServletRequestBuilder req) {
		return req.header("Authorization", operator).header("Origin", "http://localhost:3000");
	}

	private JsonNode json(MvcResult r) throws Exception {
		return JSON.readTree(r.getResponse().getContentAsString());
	}

	private JsonNode getOk(String path) throws Exception {
		return json(mvc.perform(op(get(BASE + path))).andExpect(status().isOk()).andReturn());
	}

	private MvcResult send(MockHttpServletRequestBuilder req, String body) throws Exception {
		return mvc.perform(op(req).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
	}

	private JsonNode patchOk(String path, String body) throws Exception {
		MvcResult r = send(patch(BASE + path), body);
		assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
		return json(r);
	}

	private int patchStatus(String path, String body) throws Exception {
		return send(patch(BASE + path), body).getResponse().getStatus();
	}

	private String id() {
		return "/tenants/" + company.tenantId();
	}

	private JsonNode attentionOf(UUID tenantId) throws Exception {
		for (JsonNode item : getOk("/overview").get("attention")) {
			if (tenantId.toString().equals(item.get("tenant").get("id").asString())) {
				return item.get("reasons");
			}
		}
		return null;
	}

	private List<String> kinds(JsonNode reasons) {
		List<String> out = new ArrayList<>();
		reasons.forEach(r -> out.add(r.get("kind").asString()));
		return out;
	}

	private String reasonMessage(JsonNode reasons, String kind) {
		for (JsonNode r : reasons) {
			if (kind.equals(r.get("kind").asString())) {
				return r.get("message").asString();
			}
		}
		return null;
	}

	private UUID conversation(Psychologist c, String status, String mode, Instant handedOffAt, Instant lastMessageAt) {
		UUID contact = UUID.randomUUID();
		jdbc.update("INSERT INTO contacts (id, tenant_id, phone, updated_at) VALUES (?, ?, ?, now())", contact, c.tenantId(),
				"+5511" + (long) (Math.random() * 900_000_000L + 100_000_000L));
		UUID channel = jdbc.queryForObject("SELECT id FROM channel_accounts WHERE tenant_id = ?", UUID.class, c.tenantId());
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO conversations (id, tenant_id, contact_id, channel_account_id, status, mode, handed_off_at, last_message_at, "
				+ "updated_at) VALUES (?, ?, ?, ?, CAST(? AS \"ConversationStatus\"), CAST(? AS \"ConversationMode\"), ?, ?, now())", id,
				c.tenantId(), contact, channel, status, mode, handedOffAt == null ? null : Timestamp.from(handedOffAt),
				lastMessageAt == null ? null : Timestamp.from(lastMessageAt));
		return id;
	}

	private void message(Psychologist c, UUID conversation, String direction, String sender, String delivery, Instant at) {
		jdbc.update("INSERT INTO messages (id, tenant_id, conversation_id, direction, sender_type, content, delivery_status, created_at) "
				+ "VALUES (gen_random_uuid(), ?, ?, CAST(? AS \"MessageDirection\"), CAST(? AS \"SenderType\"), 'x', "
				+ "CAST(? AS \"DeliveryStatus\"), ?)", c.tenantId(), conversation, direction, sender, delivery, Timestamp.from(at));
	}

	// ───────────── visão geral ─────────────

	@Test
	void overviewCountsCompaniesByStatus() throws Exception {
		JsonNode before = getOk("/overview");
		Psychologist suspended = fx.company(Tenant.BusinessType.SALON, false);
		jdbc.update("UPDATE tenants SET status = 'SUSPENDED' WHERE id = ?", suspended.tenantId());
		JsonNode after = getOk("/overview");
		assertThat(after.get("tenants").get("suspended").asInt()).isEqualTo(before.get("tenants").get("suspended").asInt() + 1);
		assertThat(after.get("tenants").get("active").asInt()).isEqualTo(before.get("tenants").get("active").asInt() + 0);
		assertThat(after.get("generatedAt").asString()).endsWith("Z");
		assertThat(kinds(attentionOf(suspended.tenantId()))).containsExactly("SUSPENDED");
		assertThat(reasonMessage(attentionOf(suspended.tenantId()), "SUSPENDED")).isEqualTo("Empresa suspensa");
	}

	@Test
	void overviewFlagsConversationsWaitingForAHumanForMoreThan30Minutes() throws Exception {
		Instant now = Instant.now();
		conversation(company, "OPEN", "HUMAN", now.minus(2, ChronoUnit.HOURS), now.minus(1, ChronoUnit.HOURS));
		conversation(company, "OPEN", "HUMAN", now.minus(5, ChronoUnit.MINUTES), now);
		JsonNode reasons = attentionOf(company.tenantId());
		assertThat(reasonMessage(reasons, "WAITING_HUMAN")).isEqualTo("1 conversa aguardando atendente há mais de 30 min");
		assertThat(getOk(id()).get("metrics")).isNotNull();
	}

	@Test
	void overviewFlagsFailedMessagesAndTotalsTheLast24Hours() throws Exception {
		JsonNode before = getOk("/overview");
		UUID conv = conversation(company, "OPEN", "BOT", null, Instant.now());
		message(company, conv, "OUTBOUND", "BOT", "FAILED", Instant.now().minus(1, ChronoUnit.HOURS));
		message(company, conv, "OUTBOUND", "BOT", "FAILED", Instant.now().minus(30, ChronoUnit.HOURS));
		JsonNode after = getOk("/overview");
		assertThat(after.get("failedMessages24h").asInt()).isEqualTo(before.get("failedMessages24h").asInt() + 1);
		assertThat(after.get("messages30d").asInt()).isEqualTo(before.get("messages30d").asInt() + 2);
		assertThat(after.get("conversations30d").asInt()).isEqualTo(before.get("conversations30d").asInt() + 1);
		assertThat(reasonMessage(attentionOf(company.tenantId()), "FAILED_MESSAGES")).isEqualTo("1 mensagem com falha de envio em 24h");
	}

	@Test
	void overviewFlagsUsageOverTheQuotaAndIdleCompanies() throws Exception {
		jdbc.update("UPDATE tenant_plans SET included_messages = 10 WHERE tenant_id = ?", company.tenantId());
		UUID channel = jdbc.queryForObject("SELECT id FROM channel_accounts WHERE tenant_id = ?", UUID.class, company.tenantId());
		String period = java.time.YearMonth.now(java.time.ZoneId.of("America/Sao_Paulo")).toString();
		jdbc.update("INSERT INTO usage_counters (tenant_id, channel_account_id, period, category, delivered_count, updated_at) "
				+ "VALUES (?, ?, ?, 'SERVICE', 11, now())", company.tenantId(), channel, period);
		jdbc.update("UPDATE tenants SET created_at = now() - interval '20 days' WHERE id = ?", company.tenantId());
		JsonNode reasons = attentionOf(company.tenantId());
		assertThat(kinds(reasons)).contains("OVER_QUOTA", "NO_ACTIVITY");
		assertThat(reasonMessage(reasons, "OVER_QUOTA")).isEqualTo("Consumo acima da franquia: 11 de 10 mensagens");
		assertThat(reasonMessage(reasons, "NO_ACTIVITY")).isEqualTo("Sem conversas há mais de 14 dias");
	}

	@Test
	void overviewShowsBotMessagesPerConversationOrderedByTheHighest() throws Exception {
		UUID a = conversation(company, "OPEN", "BOT", null, Instant.now());
		UUID b = conversation(company, "OPEN", "BOT", null, Instant.now());
		for (int i = 0; i < 3; i++) {
			message(company, i < 2 ? a : b, "OUTBOUND", "BOT", "DELIVERED", Instant.now());
		}
		JsonNode rows = getOk("/overview").get("messagesPerConversation");
		JsonNode mine = null;
		for (JsonNode r : rows) {
			if (company.tenantId().toString().equals(r.get("tenant").get("id").asString())) {
				mine = r;
			}
		}
		assertThat(mine.get("conversations").asInt()).isEqualTo(2);
		assertThat(mine.get("botMessages").asInt()).isEqualTo(3);
		assertThat(mine.get("perConversation").asDouble()).isEqualTo(1.5);
		assertThat(rows.get(0).get("perConversation").asDouble()).isGreaterThanOrEqualTo(mine.get("perConversation").asDouble());
	}

	// ───────────── plano ─────────────

	@Test
	void planPresetsApplyWhenChangingTheKindAndTheRestIsKept() throws Exception {
		JsonNode pro = patchOk(id() + "/plan", "{\"plan\":\"PROFESSIONAL\"}");
		assertThat(pro.get("plan").asString()).isEqualTo("PROFESSIONAL");
		assertThat(pro.get("monthlyPriceCents").asInt()).isEqualTo(24900); // preço atual do plano é mantido; só o tipo muda
		JsonNode custom = patchOk(id() + "/plan", "{\"monthlyPriceCents\":1000,\"includedMessages\":50,\"billingCycle\":\"ANNUAL\",\"startedAt\":\"2026-01-05\"}");
		assertThat(custom.get("monthlyPriceCents").asInt()).isEqualTo(1000);
		assertThat(custom.get("includedMessages").asInt()).isEqualTo(50);
		assertThat(custom.get("billingCycle").asString()).isEqualTo("ANNUAL");
		assertThat(custom.get("startedAt").asString()).isEqualTo("2026-01-05");
		assertThat(custom.get("plan").asString()).isEqualTo("PROFESSIONAL");
		assertThat(jdbc.queryForObject("SELECT metadata->'to'->>'monthlyPriceCents' FROM audit_logs WHERE tenant_id = ? AND action = 'tenant.plan_updated' ORDER BY created_at DESC LIMIT 1",
				String.class, company.tenantId())).isEqualTo("1000");
	}

	@Test
	void aCompanyWithoutAPlanGetsThePresetOfTheKind() throws Exception {
		jdbc.update("DELETE FROM tenant_plans WHERE tenant_id = ?", company.tenantId());
		JsonNode plan = patchOk(id() + "/plan", "{\"plan\":\"PROFESSIONAL\"}");
		assertThat(plan.get("monthlyPriceCents").asInt()).isEqualTo(44900);
		assertThat(plan.get("setupFeeCents").asInt()).isEqualTo(150000);
		assertThat(plan.get("includedMessages").asInt()).isEqualTo(3000);
		assertThat(plan.get("overagePriceCents").asInt()).isEqualTo(8);
		assertThat(plan.get("billingCycle").asString()).isEqualTo("MONTHLY");
		assertThat(getOk(id()).get("plan").get("plan").asString()).isEqualTo("PROFESSIONAL");
	}

	@Test
	void planRejectsEmptyUnknownAndOutOfRangeValues() throws Exception {
		assertThat(patchStatus(id() + "/plan", "{}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/plan", "{\"desconto\":1}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/plan", "{\"monthlyPriceCents\":-1}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/plan", "{\"overagePriceCents\":10001}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/plan", "{\"plan\":\"GOLD\"}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/plan", "{\"startedAt\":\"05/01/2026\"}")).isEqualTo(400);
		assertThat(patchStatus("/tenants/" + UUID.randomUUID() + "/plan", "{\"plan\":\"CUSTOM\"}")).isEqualTo(404);
	}

	// ───────────── consumo ─────────────

	@Test
	void usageAddsOutboundBalloonsAndTheInvoiceToTheCompanyUsage() throws Exception {
		jdbc.update("UPDATE tenant_plans SET monthly_price_cents = 24900, included_messages = 5, overage_price_cents = 8 WHERE tenant_id = ?", company.tenantId());
		UUID channel = jdbc.queryForObject("SELECT id FROM channel_accounts WHERE tenant_id = ?", UUID.class, company.tenantId());
		jdbc.update("INSERT INTO usage_counters (tenant_id, channel_account_id, period, category, delivered_count, estimated_cost_cents, updated_at) "
				+ "VALUES (?, ?, '2026-02', 'SERVICE', 8, 0, now())", company.tenantId(), channel);
		UUID conv = conversation(company, "OPEN", "BOT", null, Instant.parse("2026-02-10T15:00:00Z"));
		message(company, conv, "OUTBOUND", "BOT", "DELIVERED", Instant.parse("2026-02-10T15:00:00Z"));
		message(company, conv, "OUTBOUND", "BOT", "DELIVERED", Instant.parse("2026-02-11T15:00:00Z"));
		message(company, conv, "OUTBOUND", "HUMAN", "DELIVERED", Instant.parse("2026-02-12T15:00:00Z"));
		message(company, conv, "OUTBOUND", "BOT", "DELIVERED", Instant.parse("2026-03-02T15:00:00Z"));
		message(company, conv, "INBOUND", "CONTACT", "DELIVERED", Instant.parse("2026-02-12T15:00:00Z"));

		JsonNode usage = getOk(id() + "/usage?period=2026-02");
		assertThat(usage.get("period").asString()).isEqualTo("2026-02");
		assertThat(usage.get("outbound").get("bot").asInt()).isEqualTo(2);
		assertThat(usage.get("outbound").get("human").asInt()).isEqualTo(1);
		assertThat(usage.get("outbound").get("total").asInt()).isEqualTo(3);
		assertThat(usage.get("overageMessages").asInt()).isEqualTo(3);
		assertThat(usage.get("overageCents").asInt()).isEqualTo(24);
		assertThat(usage.get("planDetails").get("monthlyPriceCents").asInt()).isEqualTo(24900);
		assertThat(usage.get("invoiceCents").asInt()).isEqualTo(24924);
		assertThat(getOk(id() + "/usage").get("period").asString()).matches("\\d{4}-\\d{2}");
		mvc.perform(op(get(BASE + id() + "/usage?period=fev"))).andExpect(status().isBadRequest());
		mvc.perform(op(get(BASE + "/tenants/" + UUID.randomUUID() + "/usage"))).andExpect(status().isNotFound());
	}

	// ───────────── configurações ─────────────

	@Test
	void settingsShowTheSameViewAsThePanel() throws Exception {
		JsonNode s = getOk(id() + "/settings");
		assertThat(s.get("tenant").get("slug").asString()).isEqualTo(company.slug());
		assertThat(s.get("slotIntervalMinutes").asInt()).isPositive();
		assertThat(s.get("vocabulary").has("customer")).isTrue();
		assertThat(s.get("simulatorEnabled").asBoolean()).isTrue();
		assertThat(s.get("simulatorAccessCodeRequired").asBoolean()).isFalse();
	}

	@Test
	void settingsAcceptVocabularyAndTheSimulatorAndNeverAuditTheCode() throws Exception {
		JsonNode s = patchOk(id() + "/settings", "{\"name\":\"Clínica Nova\",\"slotIntervalMinutes\":20,\"simulatorEnabled\":false,"
				+ "\"simulatorAccessCode\":\"demo-1234\",\"vocabulary\":{\"customer\":\"cliente\",\"service\":\"exame\",\"services\":\"exames\",\"appointment\":\"consulta\"}}");
		assertThat(s.get("tenant").get("name").asString()).isEqualTo("Clínica Nova");
		assertThat(s.get("slotIntervalMinutes").asInt()).isEqualTo(20);
		assertThat(s.get("simulatorEnabled").asBoolean()).isFalse();
		assertThat(s.get("simulatorAccessCodeRequired").asBoolean()).isTrue();
		assertThat(s.get("vocabulary").get("service").asString()).isEqualTo("exame");
		String audited = jdbc.queryForObject("SELECT metadata::text FROM audit_logs WHERE tenant_id = ? AND action = 'tenant.settings_updated'", String.class, company.tenantId());
		assertThat(audited).contains("\"simulatorAccessCode\": \"set\"").doesNotContain("demo-1234");

		JsonNode removed = patchOk(id() + "/settings", "{\"simulatorAccessCode\":null}");
		assertThat(removed.get("simulatorAccessCodeRequired").asBoolean()).isFalse();
		assertThat(jdbc.queryForObject("SELECT simulator_access_code_hash FROM tenant_settings WHERE tenant_id = ?", String.class, company.tenantId())).isNull();
	}

	@Test
	void settingsRejectWhatThePanelOnlyAllowsAndBadValues() throws Exception {
		assertThat(patchStatus(id() + "/settings", "{}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/settings", "{\"publicBookingEnabled\":true}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/settings", "{\"simulatorAccessCode\":\"abc\"}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/settings", "{\"vocabulary\":{\"customer\":\"x\"}}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/settings", "{\"slotIntervalMinutes\":1}")).isEqualTo(400);
		assertThat(patchStatus("/tenants/" + UUID.randomUUID() + "/settings", "{\"name\":\"Ab\"}")).isEqualTo(404);
	}

	// ───────────── nova empresa ─────────────

	private MvcResult create(String body) throws Exception {
		return send(post(BASE + "/tenants"), body);
	}

	@Test
	void createsACompanyFromTheTemplateWithTheFirstAdminInvite() throws Exception {
		String slug = "nova-" + UUID.randomUUID().toString().substring(0, 8);
		String email = "dono-" + slug + "@teste.com";
		MvcResult r = create("{\"name\":\"Clínica Nova\",\"slug\":\"" + slug + "\",\"businessType\":\"CLINIC\",\"firstAdmin\":{\"name\":\"Dona Ana\",\"email\":\"" + email + "\"}}");
		assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
		JsonNode body = json(r);
		assertThat(body.get("tenant").get("slug").asString()).isEqualTo(slug);
		assertThat(body.get("tenant").get("timezone").asString()).isEqualTo("America/Sao_Paulo");
		assertThat(body.get("tenant").get("counts").get("services").asInt()).isPositive();
		assertThat(body.get("simulatorUrl").asString()).endsWith("/simulator/" + slug);
		assertThat(body.get("invite").get("email").asString()).isEqualTo(email);
		assertThat(body.get("invite").get("role").asString()).isEqualTo("ADMIN");
		mvc.perform(get("/api/v1/auth/invites/" + body.get("invite").get("token").asString())).andExpect(status().isOk());
		mvc.perform(get("/api/v1/simulator/" + slug)).andExpect(status().isOk());
		assertThat(jdbc.queryForObject("SELECT name FROM users WHERE email = ? AND password_hash IS NULL", String.class, email)).isEqualTo("Dona Ana");
		UUID tenantId = UUID.fromString(body.get("tenant").get("id").asString());
		assertThat(jdbc.queryForList("SELECT action FROM audit_logs WHERE tenant_id = ?", String.class, tenantId)).contains("tenant.created", "user.invited");
	}

	@Test
	void templateOverridesReplaceTheDefaultsBeforeCreating() throws Exception {
		String slug = "ajuste-" + UUID.randomUUID().toString().substring(0, 8);
		MvcResult r = create("{\"name\":\"Salão Ajustado\",\"slug\":\"" + slug + "\",\"businessType\":\"SALON\",\"timezone\":\"America/Manaus\","
				+ "\"template\":{\"services\":[{\"name\":\"Corte\",\"description\":\"Corte simples\",\"durationMinutes\":45}],"
				+ "\"messages\":{\"welcome\":\"Oi, bem-vindo!\"},\"vocabulary\":{\"customer\":\"cliente\",\"service\":\"serviço\",\"services\":\"serviços\",\"appointment\":\"horário\"}}}");
		assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
		JsonNode body = json(r);
		UUID tenantId = UUID.fromString(body.get("tenant").get("id").asString());
		assertThat(body.get("tenant").get("timezone").asString()).isEqualTo("America/Manaus");
		assertThat(body.get("invite").isNull()).isTrue();
		assertThat(jdbc.queryForList("SELECT name FROM services WHERE tenant_id = ?", String.class, tenantId)).containsExactly("Corte");
		assertThat(jdbc.queryForObject("SELECT messages->>'welcome' FROM tenant_settings WHERE tenant_id = ?", String.class, tenantId)).isEqualTo("Oi, bem-vindo!");
		assertThat(jdbc.queryForObject("SELECT messages->>'handoff' FROM tenant_settings WHERE tenant_id = ?", String.class, tenantId)).isNotBlank();
		assertThat(jdbc.queryForObject("SELECT vocabulary->>'appointment' FROM tenant_settings WHERE tenant_id = ?", String.class, tenantId)).isEqualTo("horário");
	}

	@Test
	void createRefusesTakenReservedAndInvalidInput() throws Exception {
		assertThat(create("{\"name\":\"X Y\",\"slug\":\"" + company.slug() + "\",\"businessType\":\"CLINIC\"}").getResponse().getStatus()).isEqualTo(409);
		assertThat(create("{\"name\":\"X Y\",\"slug\":\"painel\",\"businessType\":\"CLINIC\"}").getResponse().getStatus()).isEqualTo(400);
		assertThat(create("{\"name\":\"X\",\"slug\":\"ok-slug-1\",\"businessType\":\"CLINIC\"}").getResponse().getStatus()).isEqualTo(400);
		assertThat(create("{\"name\":\"Xy\",\"slug\":\"ok-slug-2\",\"businessType\":\"BANCO\"}").getResponse().getStatus()).isEqualTo(400);
		assertThat(create("{\"name\":\"Xy\",\"slug\":\"ok-slug-3\",\"businessType\":\"CLINIC\",\"timezone\":\"Marte/Olimpo\"}").getResponse().getStatus()).isEqualTo(400);
		assertThat(create("{\"name\":\"Xy\",\"slug\":\"ok-slug-4\",\"businessType\":\"CLINIC\",\"firstAdmin\":{\"email\":\"sem-arroba\"}}").getResponse().getStatus()).isEqualTo(400);
		assertThat(create("{\"name\":\"Xy\",\"slug\":\"ok-slug-5\",\"businessType\":\"CLINIC\",\"template\":{\"services\":[{\"name\":\"" + "n".repeat(25) + "\",\"durationMinutes\":30}]}}").getResponse().getStatus()).isEqualTo(400);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM tenants WHERE slug LIKE 'ok-slug-%'", Integer.class)).isZero();
	}

	@Test
	void anExistingUserIsNotRecreatedByTheFirstAdminInvite() throws Exception {
		User existing = auth.user();
		String slug = "outra-" + UUID.randomUUID().toString().substring(0, 8);
		MvcResult r = create("{\"name\":\"Outra Empresa\",\"slug\":\"" + slug + "\",\"businessType\":\"PSYCHOLOGIST\",\"firstAdmin\":{\"name\":\"Outro Nome\",\"email\":\"" + existing.getEmail() + "\"}}");
		assertThat(r.getResponse().getStatus()).isEqualTo(201);
		assertThat(jdbc.queryForObject("SELECT name FROM users WHERE email = ?", String.class, existing.getEmail())).isEqualTo(existing.getName());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, existing.getEmail())).isEqualTo(1);
	}
}
