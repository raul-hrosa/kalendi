package com.rhrosa.automation.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Visão geral, plano e criação de empresas (psicóloga) no console. */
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
	@Autowired
	com.rhrosa.automation.support.RecordingMailer mailer;

	String operator;
	Psychologist company;

	@BeforeEach
	void setUp() {
		User op = auth.user();
		auth.makePlatformAdmin(op);
		operator = "Bearer " + tokens.sign(op.getId(), null).token();
		company = fx.company(false);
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

	/** Uma sessão marcada, para a empresa contar como "com atividade". */
	private void appointment(Psychologist c, Instant createdAt) {
		long slot = jdbc.queryForObject("SELECT count(*) FROM appointments WHERE tenant_id = ?", Long.class, c.tenantId());
		UUID contact = UUID.randomUUID();
		jdbc.update("INSERT INTO contacts (id, tenant_id, phone, updated_at) VALUES (?, ?, ?, now())", contact, c.tenantId(),
				"+5511" + (long) (Math.random() * 900_000_000L + 100_000_000L));
		var start = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).plusDays(3).plusHours(slot);
		jdbc.update("INSERT INTO appointments (id, tenant_id, contact_id, service_id, source, scheduled_at, ends_at, status, "
				+ "created_at, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, 'ADMIN', ?, ?, 'CONFIRMED', ?, now())",
				c.tenantId(), contact, c.serviceId(), start, start.plusMinutes(50), java.sql.Timestamp.from(createdAt));
	}

	// ───────────── visão geral ─────────────

	@Test
	void overviewCountsCompaniesByStatus() throws Exception {
		JsonNode before = getOk("/overview");
		Psychologist suspended = fx.company(false);
		jdbc.update("UPDATE tenants SET status = 'SUSPENDED' WHERE id = ?", suspended.tenantId());
		JsonNode after = getOk("/overview");
		assertThat(after.get("tenants").get("suspended").asInt()).isEqualTo(before.get("tenants").get("suspended").asInt() + 1);
		assertThat(after.get("tenants").get("active").asInt()).isEqualTo(before.get("tenants").get("active").asInt());
		assertThat(after.get("generatedAt").asString()).endsWith("Z");
		assertThat(kinds(attentionOf(suspended.tenantId()))).containsExactly("SUSPENDED");
		assertThat(reasonMessage(attentionOf(suspended.tenantId()), "SUSPENDED")).isEqualTo("Empresa suspensa");
	}

	@Test
	void overviewCountsTheAppointmentsOfTheLast30Days() throws Exception {
		JsonNode before = getOk("/overview");
		appointment(company, Instant.now().minus(1, ChronoUnit.DAYS));
		appointment(company, Instant.now().minus(45, ChronoUnit.DAYS));
		JsonNode after = getOk("/overview");
		assertThat(after.get("appointments30d").asInt()).isEqualTo(before.get("appointments30d").asInt() + 1);
		assertThat(getOk(id()).get("counts").get("appointments30d").asInt()).isEqualTo(1);
	}

	@Test
	void overviewFlagsIdleCompaniesButNotTheOnesWithRecentAppointments() throws Exception {
		jdbc.update("UPDATE tenants SET created_at = now() - interval '20 days' WHERE id = ?", company.tenantId());
		assertThat(reasonMessage(attentionOf(company.tenantId()), "NO_ACTIVITY")).isEqualTo("Sem agendamentos há mais de 14 dias");

		appointment(company, Instant.now().minus(2, ChronoUnit.DAYS));
		assertThat(attentionOf(company.tenantId())).isNull();
	}

	@Test
	void aNewCompanyIsNotFlaggedAsIdle() throws Exception {
		assertThat(attentionOf(company.tenantId())).isNull();
	}

	// ───────────── plano ─────────────

	@Test
	void planPresetsApplyWhenChangingTheKindAndTheRestIsKept() throws Exception {
		JsonNode pro = patchOk(id() + "/plan", "{\"plan\":\"PROFESSIONAL\"}");
		assertThat(pro.get("plan").asString()).isEqualTo("PROFESSIONAL");
		assertThat(pro.get("monthlyPriceCents").asInt()).isEqualTo(1990); // preço atual do plano é mantido; só o tipo muda
		JsonNode custom = patchOk(id() + "/plan", "{\"monthlyPriceCents\":1000,\"billingCycle\":\"ANNUAL\",\"startedAt\":\"2026-01-05\"}");
		assertThat(custom.get("monthlyPriceCents").asInt()).isEqualTo(1000);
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
		assertThat(plan.get("monthlyPriceCents").asInt()).isEqualTo(4990);
		assertThat(plan.get("setupFeeCents").asInt()).isZero();
		assertThat(plan.get("billingCycle").asString()).isEqualTo("MONTHLY");
		assertThat(getOk(id()).get("plan").get("plan").asString()).isEqualTo("PROFESSIONAL");
	}

	@Test
	void planRejectsEmptyUnknownAndOutOfRangeValues() throws Exception {
		assertThat(patchStatus(id() + "/plan", "{}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/plan", "{\"desconto\":1}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/plan", "{\"includedMessages\":50}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/plan", "{\"monthlyPriceCents\":-1}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/plan", "{\"plan\":\"GOLD\"}")).isEqualTo(400);
		assertThat(patchStatus(id() + "/plan", "{\"startedAt\":\"05/01/2026\"}")).isEqualTo(400);
		assertThat(patchStatus("/tenants/" + UUID.randomUUID() + "/plan", "{\"plan\":\"CUSTOM\"}")).isEqualTo(404);
	}

	// ───────────── criar empresa ─────────────

	private MvcResult create(String body) throws Exception {
		return send(post(BASE + "/tenants"), body);
	}

	@Test
	void createsAPsychologistWithTheFirstAdminInvite() throws Exception {
		String slug = "nova-" + UUID.randomUUID().toString().substring(0, 8);
		String email = "dono-" + slug + "@teste.com";
		MvcResult r = create("{\"name\":\"Psi Nova\",\"slug\":\"" + slug + "\",\"firstAdmin\":{\"name\":\"Dona Ana\",\"email\":\"" + email + "\"}}");
		assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
		JsonNode body = json(r);
		assertThat(body.get("tenant").get("slug").asString()).isEqualTo(slug);
		assertThat(body.get("tenant").get("businessType").asString()).isEqualTo("PSYCHOLOGIST");
		assertThat(body.get("tenant").get("timezone").asString()).isEqualTo("America/Sao_Paulo");
		assertThat(body.get("tenant").get("counts").get("services").asInt()).isEqualTo(1);
		assertThat(body.get("publicBookingUrl").asString()).endsWith("/agenda/" + slug);
		assertThat(body.get("invite").get("email").asString()).isEqualTo(email);
		assertThat(body.get("invite").get("role").asString()).isEqualTo("ADMIN");
		mvc.perform(get("/api/v1/auth/invites/" + body.get("invite").get("token").asString())).andExpect(status().isOk());
		assertThat(jdbc.queryForObject("SELECT name FROM users WHERE email = ? AND password_hash IS NULL", String.class, email)).isEqualTo("Dona Ana");
		UUID tenantId = UUID.fromString(body.get("tenant").get("id").asString());
		assertThat(jdbc.queryForObject("SELECT name FROM services WHERE tenant_id = ?", String.class, tenantId)).isEqualTo("Sessão");
		assertThat(jdbc.queryForList("SELECT action FROM audit_logs WHERE tenant_id = ?", String.class, tenantId)).contains("tenant.created", "user.invited");
	}

	@Test
	void creatingACompanyEmailsTheInviteToTheFirstAdminAndStartsTheThirtyDayTrial() throws Exception {
		String slug = "convite-" + UUID.randomUUID().toString().substring(0, 8);
		String email = "dona-" + slug + "@teste.com";
		MvcResult r = create("{\"name\":\"Psi Convidada\",\"slug\":\"" + slug + "\",\"firstAdmin\":{\"name\":\"Dona Bia\",\"email\":\"" + email + "\"}}");
		assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
		JsonNode body = json(r);

		org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5)).until(() -> !mailer.sentTo(email).isEmpty());
		com.rhrosa.automation.mail.MailMessage mail = mailer.sentTo(email).get(0);
		assertThat(mail.subject()).contains("convid");
		assertThat(mail.text()).contains("Dona Bia").contains("/convite/" + body.get("invite").get("token").asString());
		assertThat(mail.html()).contains("/convite/" + body.get("invite").get("token").asString());

		UUID tenantId = UUID.fromString(body.get("tenant").get("id").asString());
		java.time.Instant ends = jdbc.queryForObject("SELECT trial_ends_at FROM subscriptions WHERE tenant_id = ?", java.sql.Timestamp.class,
				tenantId).toInstant();
		java.time.Instant in30 = java.time.Instant.now().plus(30, java.time.temporal.ChronoUnit.DAYS);
		assertThat(ends).isBetween(in30.minusSeconds(120), in30.plusSeconds(120));
	}

	@Test
	void creatingACompanyWithoutAFirstAdminSendsNoEmail() throws Exception {
		mailer.reset();
		String slug = "sem-dono-" + UUID.randomUUID().toString().substring(0, 8);
		assertThat(create("{\"name\":\"Psi Sem Dono\",\"slug\":\"" + slug + "\"}").getResponse().getStatus()).isEqualTo(201);
		org.junit.jupiter.api.Assertions.assertTrue(mailer.sent().isEmpty());
	}

	@Test
	void createAcceptsATimezoneAndNoFirstAdmin() throws Exception {
		String slug = "manaus-" + UUID.randomUUID().toString().substring(0, 8);
		MvcResult r = create("{\"name\":\"Psi Manaus\",\"slug\":\"" + slug + "\",\"timezone\":\"America/Manaus\"}");
		assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
		JsonNode body = json(r);
		assertThat(body.get("tenant").get("timezone").asString()).isEqualTo("America/Manaus");
		assertThat(body.get("invite").isNull()).isTrue();
	}

	@Test
	void createRefusesTakenReservedAndInvalidInput() throws Exception {
		assertThat(create("{\"name\":\"X Y\",\"slug\":\"" + company.slug() + "\"}").getResponse().getStatus()).isEqualTo(409);
		assertThat(create("{\"name\":\"X Y\",\"slug\":\"painel\"}").getResponse().getStatus()).isEqualTo(400);
		assertThat(create("{\"name\":\"X\",\"slug\":\"ok-slug-1\"}").getResponse().getStatus()).isEqualTo(400);
		assertThat(create("{\"name\":\"Xy\",\"slug\":\"ok-slug-2\",\"businessType\":\"CLINIC\"}").getResponse().getStatus()).isEqualTo(400);
		assertThat(create("{\"name\":\"Xy\",\"slug\":\"ok-slug-3\",\"timezone\":\"Marte/Olimpo\"}").getResponse().getStatus()).isEqualTo(400);
		assertThat(create("{\"name\":\"Xy\",\"slug\":\"ok-slug-4\",\"firstAdmin\":{\"email\":\"sem-arroba\"}}").getResponse().getStatus()).isEqualTo(400);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM tenants WHERE slug LIKE 'ok-slug-%'", Integer.class)).isZero();
	}

	@Test
	void anExistingUserIsNotRecreatedByTheFirstAdminInvite() throws Exception {
		User existing = auth.user();
		String slug = "outra-" + UUID.randomUUID().toString().substring(0, 8);
		MvcResult r = create("{\"name\":\"Outra Empresa\",\"slug\":\"" + slug + "\",\"firstAdmin\":{\"name\":\"Outro Nome\",\"email\":\"" + existing.getEmail() + "\"}}");
		assertThat(r.getResponse().getStatus()).isEqualTo(201);
		assertThat(jdbc.queryForObject("SELECT name FROM users WHERE email = ?", String.class, existing.getEmail())).isEqualTo(existing.getName());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, existing.getEmail())).isEqualTo(1);
	}
}
