package com.rhrosa.automation.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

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

/** Cortesia: meses de acesso concedidos pelo console, sem passar pelo provedor de cobrança. */
class PlatformCourtesyIT extends PostgresIT {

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
		company = fx.company(false);
	}

	private MockHttpServletRequestBuilder op(MockHttpServletRequestBuilder req) {
		return req.header("Authorization", operator).header("Origin", "http://localhost:3000");
	}

	private MvcResult grantRaw(String body) throws Exception {
		return mvc.perform(op(post(BASE + "/tenants/" + company.tenantId() + "/courtesy"))
				.contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
	}

	private JsonNode grant(int months) throws Exception {
		MvcResult r = grantRaw("{\"months\":" + months + ",\"reason\":\"Cliente piloto\"}");
		assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
		return JSON.readTree(r.getResponse().getContentAsString());
	}

	private void trial(int daysLeft) {
		jdbc.update("INSERT INTO subscriptions (tenant_id, trial_ends_at, updated_at) VALUES (?, ?, now())",
				company.tenantId(), java.sql.Timestamp.from(Instant.now().plus(daysLeft, ChronoUnit.DAYS)));
	}

	private Instant courtesyUntil() {
		return jdbc.queryForObject("SELECT courtesy_until FROM subscriptions WHERE tenant_id = ?",
				java.sql.Timestamp.class, company.tenantId()).toInstant();
	}

	private static boolean near(Instant actual, Instant expected) {
		return Math.abs(ChronoUnit.MINUTES.between(actual, expected)) < 5;
	}

	@Test
	void aCompanyWithoutSubscriptionGetsOneAndTheMonthsStartNow() throws Exception {
		JsonNode out = grant(3);

		assertThat(out.get("readOnly").asBoolean()).isFalse();
		assertThat(near(Instant.parse(out.get("courtesyUntil").asString()),
				Instant.now().atZone(java.time.ZoneOffset.UTC).plusMonths(3).toInstant())).isTrue();
		assertThat(near(courtesyUntil(), Instant.now().atZone(java.time.ZoneOffset.UTC).plusMonths(3).toInstant()))
				.isTrue();
	}

	@Test
	void aSecondGrantStartsWhereTheFirstEnded() throws Exception {
		grant(1);
		Instant first = courtesyUntil();

		grant(2);

		assertThat(near(courtesyUntil(), first.atZone(java.time.ZoneOffset.UTC).plusMonths(2).toInstant())).isTrue();
	}

	@Test
	void theMonthsStartAfterATrialThatIsStillRunning() throws Exception {
		trial(10);
		Instant trialEnd = jdbc.queryForObject("SELECT trial_ends_at FROM subscriptions WHERE tenant_id = ?",
				java.sql.Timestamp.class, company.tenantId()).toInstant();

		grant(1);

		assertThat(near(courtesyUntil(), trialEnd.atZone(java.time.ZoneOffset.UTC).plusMonths(1).toInstant())).isTrue();
	}

	@Test
	void whileTheCourtesyLastsTheCompanyCanWriteAndAfterItItIsReadOnlyAgain() throws Exception {
		trial(0);
		jdbc.update("UPDATE subscriptions SET trial_ends_at = now() - interval '1 day' WHERE tenant_id = ?",
				company.tenantId());
		String panel = "Bearer " + fx.panelToken(company.tenantId());
		String newPatient = "{\"name\":\"Ana Souza\",\"phone\":\"" + PublicFixtures.phone() + "\"}";
		mvc.perform(post("/api/v1/contacts").header("Authorization", panel).header("Origin", "http://localhost:3000")
				.contentType(MediaType.APPLICATION_JSON).content(newPatient)).andExpect(status().isForbidden());

		grant(1);
		mvc.perform(post("/api/v1/contacts").header("Authorization", panel).header("Origin", "http://localhost:3000")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Bia Lima\",\"phone\":\"" + PublicFixtures.phone() + "\"}"))
				.andExpect(status().isOk());

		jdbc.update("UPDATE subscriptions SET courtesy_until = now() - interval '1 minute' WHERE tenant_id = ?",
				company.tenantId());
		mvc.perform(post("/api/v1/contacts").header("Authorization", panel).header("Origin", "http://localhost:3000")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Caio Reis\",\"phone\":\"" + PublicFixtures.phone() + "\"}"))
				.andExpect(status().isForbidden());
	}

	@Test
	void thePsychologistSeesTheCourtesyEndOnTheSubscriptionScreen() throws Exception {
		grant(2);

		String body = mvc.perform(get("/api/v1/billing").header("Authorization", "Bearer " + fx.panelToken(company.tenantId())))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

		assertThat(JSON.readTree(body).get("courtesyUntil").asString()).isEqualTo(courtesyUntil().toString().replace("Z", "Z"));
	}

	@Test
	void aPaidActiveSubscriptionIsNotTouchedBecauseTheProviderKeepsCharging() throws Exception {
		trial(1);
		jdbc.update("UPDATE subscriptions SET status = 'ACTIVE' WHERE tenant_id = ?", company.tenantId());

		MvcResult r = grantRaw("{\"months\":1,\"reason\":\"Cliente piloto\"}");

		assertThat(r.getResponse().getStatus()).isEqualTo(409);
		assertThat(jdbc.queryForObject("SELECT courtesy_until FROM subscriptions WHERE tenant_id = ?", Object.class,
				company.tenantId())).isNull();
	}

	@Test
	void monthsAndReasonAreValidated() throws Exception {
		for (String bad : new String[] { "{\"months\":0,\"reason\":\"Cliente piloto\"}",
				"{\"months\":13,\"reason\":\"Cliente piloto\"}", "{\"months\":1.5,\"reason\":\"Cliente piloto\"}",
				"{\"months\":\"2\",\"reason\":\"Cliente piloto\"}", "{\"reason\":\"Cliente piloto\"}",
				"{\"months\":1}", "{\"months\":1,\"reason\":\"ok\"}",
				"{\"months\":1,\"reason\":\"Cliente piloto\",\"extra\":true}", "{}" }) {
			assertThat(grantRaw(bad).getResponse().getStatus()).as(bad).isEqualTo(400);
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM subscriptions WHERE tenant_id = ?", Integer.class,
				company.tenantId())).isZero();
	}

	@Test
	void anUnknownCompanyIs404() throws Exception {
		mvc.perform(op(post(BASE + "/tenants/" + java.util.UUID.randomUUID() + "/courtesy"))
				.contentType(MediaType.APPLICATION_JSON).content("{\"months\":1,\"reason\":\"Cliente piloto\"}"))
				.andExpect(status().isNotFound());
	}

	@Test
	void aCompanyAdminCannotGrantItself() throws Exception {
		mvc.perform(post(BASE + "/tenants/" + company.tenantId() + "/courtesy")
				.header("Authorization", "Bearer " + fx.panelToken(company.tenantId()))
				.header("Origin", "http://localhost:3000").contentType(MediaType.APPLICATION_JSON)
				.content("{\"months\":12,\"reason\":\"Cliente piloto\"}")).andExpect(status().isForbidden());
	}

	@Test
	void theGrantIsAuditedWithMonthsReasonAndEnd() throws Exception {
		grant(2);

		assertThat(jdbc.queryForObject(
				"SELECT metadata->>'months' || '|' || (metadata->>'reason') FROM audit_logs WHERE tenant_id = ? AND action = 'subscription.courtesy_granted'",
				String.class, company.tenantId())).isEqualTo("2|Cliente piloto");
		assertThat(jdbc.queryForObject(
				"SELECT metadata->>'until' FROM audit_logs WHERE tenant_id = ? AND action = 'subscription.courtesy_granted'",
				String.class, company.tenantId())).isNotBlank();
	}

	@Test
	void theCompanyDetailShowsTheSubscription() throws Exception {
		JsonNode without = JSON.readTree(mvc.perform(op(get(BASE + "/tenants/" + company.tenantId())))
				.andReturn().getResponse().getContentAsString());
		assertThat(without.get("subscription").isNull()).isTrue();

		grant(1);

		JsonNode with = JSON.readTree(mvc.perform(op(get(BASE + "/tenants/" + company.tenantId()))).andReturn()
				.getResponse().getContentAsString()).get("subscription");
		assertThat(with.get("status").asString()).isEqualTo("TRIAL");
		assertThat(with.get("courtesyUntil").asString()).isNotBlank();
		assertThat(with.get("readOnly").asBoolean()).isFalse();
	}
}
