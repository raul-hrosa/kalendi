package com.rhrosa.automation.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.rhrosa.automation.support.AsaasStub;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.support.PostgresIT;

import tools.jackson.databind.json.JsonMapper;

class BillingIT extends PostgresIT {

	private static final String WEBHOOK_TOKEN = "test-asaas-webhook-token";

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Autowired
	JdbcTemplate jdbc;

	@BeforeEach
	void clean() {
		AsaasStub.reset();
		jdbc.update("INSERT INTO plans (key, name, monthly_price_cents, active, sort_order) "
				+ "VALUES ('PRO', 'Profissional', 4990, true, 100) ON CONFLICT (key) DO UPDATE SET active = true");
		jdbc.update("INSERT INTO plan_features (plan_key, feature_key, quota) VALUES ('PRO', 'WHATSAPP_MESSAGES', 300) "
				+ "ON CONFLICT DO NOTHING");
	}

	/** Conta com teste grátis (como no cadastro real): assinatura TRIAL por 14 dias (a duração real vem do cadastro, testada em SignupIT). */
	private Session trial() {
		Session s = fx.sessionWithSettings();
		jdbc.update("INSERT INTO subscriptions (tenant_id, trial_ends_at, updated_at) VALUES (?, ?, now())",
				s.tenant().getId(), java.sql.Timestamp.from(Instant.now().plus(14, ChronoUnit.DAYS)));
		return s;
	}

	private void expireTrial(Session s) {
		jdbc.update("UPDATE subscriptions SET trial_ends_at = now() - interval '1 minute' WHERE tenant_id = ?",
				s.tenant().getId());
	}

	private String statusOf(Session s) {
		return jdbc.queryForObject("SELECT status::text FROM subscriptions WHERE tenant_id = ?", String.class,
				s.tenant().getId());
	}

	private String checkout(Session s, String plan) throws Exception {
		mvc.perform(post("/api/v1/billing/checkout").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"planKey\":\"" + plan + "\"}"))
				.andExpect(status().isCreated());
		return jdbc.queryForObject("SELECT gateway_subscription_id FROM subscriptions WHERE tenant_id = ?",
				String.class, s.tenant().getId());
	}

	private ResultActions webhook(String event, String subscriptionId, String token) throws Exception {
		var req = post("/api/v1/billing/webhook").contentType(MediaType.APPLICATION_JSON);
		if (token != null) {
			req.header("asaas-access-token", token);
		}
		String body = event.equals("SUBSCRIPTION_DELETED")
				? "{\"event\":\"" + event + "\",\"subscription\":{\"id\":\"" + subscriptionId + "\"}}"
				: "{\"event\":\"" + event + "\",\"payment\":{\"subscription\":\"" + subscriptionId
						+ "\",\"dueDate\":\"2031-01-10\"}}";
		return mvc.perform(req.content(body));
	}

	private ResultActions deliver(String event, String subscriptionId) throws Exception {
		return webhook(event, subscriptionId, WEBHOOK_TOKEN);
	}

	// ---- estado ----

	@Test
	void aNewAccountIsInTrialForFourteenDays() throws Exception {
		Session s = trial();
		mvc.perform(get("/api/v1/billing").header("Authorization", s.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("TRIAL")).andExpect(jsonPath("$.planKey").value("BASIC"))
				.andExpect(jsonPath("$.daysLeft").value(14)).andExpect(jsonPath("$.readOnly").value(false))
				.andExpect(jsonPath("$.currentPeriodEnd").value((Object) null));
	}

	@Test
	void aCompanyWithoutASubscriptionHasNoBilling() throws Exception {
		Session s = fx.session();
		mvc.perform(get("/api/v1/billing").header("Authorization", s.bearer())).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.message").value("Assinatura não encontrado"));
	}

	// ---- somente leitura ----

	@Test
	void anExpiredTrialBlocksWritesButStillReadsAndPays() throws Exception {
		Session s = trial();
		expireTrial(s);
		mvc.perform(post("/api/v1/appointments").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.code").value("SUBSCRIPTION_REQUIRED"));
		mvc.perform(get("/api/v1/appointments").header("Authorization", s.bearer())).andExpect(status().isOk());
		mvc.perform(get("/api/v1/billing").header("Authorization", s.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.daysLeft").value(0)).andExpect(jsonPath("$.readOnly").value(true));
		// o pagamento nunca fica trancado
		mvc.perform(post("/api/v1/billing/checkout").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"planKey\":\"BASIC\"}"))
				.andExpect(status().isCreated());
	}

	@Test
	void aCompanyWithoutASubscriptionIsNeverBlocked() throws Exception {
		Session s = fx.session();
		mvc.perform(post("/api/v1/appointments").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
	}

	// ---- checkout ----

	@Test
	void checkoutReturnsThePaymentPageAndSavesTheIdsAndThePlan() throws Exception {
		Session s = trial();
		mvc.perform(post("/api/v1/billing/checkout").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"planKey\":\"PRO\"}"))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.checkoutUrl").value(org.hamcrest.Matchers.startsWith("https://asaas.test/i/")));
		var row = jdbc.queryForMap("SELECT plan_key AS plan_key, gateway_customer_id, gateway_subscription_id, status::text AS status "
				+ "FROM subscriptions WHERE tenant_id = ?", s.tenant().getId());
		assertThat(row.get("plan_key")).isEqualTo("PRO");
		assertThat(row.get("status")).isEqualTo("TRIAL");
		assertThat((String) row.get("gateway_customer_id")).startsWith("cus_");
		assertThat((String) row.get("gateway_subscription_id")).startsWith("sub_");
		var plan = jdbc.queryForMap("SELECT plan::text AS plan, monthly_price_cents, included_messages, setup_fee_cents "
				+ "FROM tenant_plans WHERE tenant_id = ?", s.tenant().getId());
		assertThat(plan.get("plan")).isEqualTo("CUSTOM");
		assertThat(plan.get("monthly_price_cents")).isEqualTo(4990);
		assertThat(plan.get("included_messages")).isEqualTo(300);
		assertThat(plan.get("setup_fee_cents")).isEqualTo(0);
	}

	@Test
	void theCompletePlanKeepsItsLegacyKindWhenTheOwnerActivatesIt() throws Exception {
		Session s = trial();
		jdbc.update("UPDATE plans SET active = true WHERE key = 'COMPLETE'");
		try {
			checkout(s, "COMPLETE");
		}
		finally {
			jdbc.update("UPDATE plans SET active = false WHERE key = 'COMPLETE'");
		}
		assertThat(jdbc.queryForObject("SELECT plan::text FROM tenant_plans WHERE tenant_id = ?", String.class,
				s.tenant().getId())).isEqualTo("PROFESSIONAL");
	}

	@Test
	void anInactivePlanCannotBeBoughtAndNothingIsCreatedAtTheProvider() throws Exception {
		Session s = trial();
		mvc.perform(post("/api/v1/billing/checkout").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"planKey\":\"COMPLETE\"}"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.details[0].path").value("planKey"));
		assertThat(AsaasStub.calls("POST", "/customers")).isEmpty();
	}

	@Test
	void thePriceComesFromTheCatalogAtTheMomentOfTheCheckout() throws Exception {
		Session s = trial();
		jdbc.update("UPDATE plans SET monthly_price_cents = 2490 WHERE key = 'BASIC'");
		try {
			checkout(s, "BASIC");
		}
		finally {
			jdbc.update("UPDATE plans SET monthly_price_cents = 1990 WHERE key = 'BASIC'");
		}
		assertThat(AsaasStub.calls("POST", "/subscriptions").get(0).body()).contains("24.9");
		assertThat(jdbc.queryForObject("SELECT monthly_price_cents FROM tenant_plans WHERE tenant_id = ?", Integer.class,
				s.tenant().getId())).isEqualTo(2490);
	}

	@Test
	void thePublicPlanListHasOnlyActivePlansWithTheirActiveAddons() throws Exception {
		Session s = trial();
		jdbc.update("INSERT INTO addons (key, name, monthly_price_cents, active, sort_order) VALUES "
				+ "('ADD_ON1', 'Ligado', 500, true, 100), ('ADD_OFF', 'Desligado', 700, false, 100) ON CONFLICT DO NOTHING");
		jdbc.update("INSERT INTO plan_addons (plan_key, addon_key) VALUES ('PRO', 'ADD_ON1'), ('PRO', 'ADD_OFF') ON CONFLICT DO NOTHING");
		var body = mvc.perform(get("/api/v1/billing/plans").header("Authorization", s.bearer()))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		var plans = JSON.readTree(body);
		var keys = plans.findValuesAsString("key");
		assertThat(keys).contains("BASIC", "PRO").doesNotContain("COMPLETE", "ADD_OFF");
		for (var p : plans) {
			if (p.path("key").asString().equals("PRO")) {
				assertThat(p.path("addons").findValuesAsString("key")).containsExactly("ADD_ON1");
				assertThat(p.path("monthlyPriceCents").asInt()).isEqualTo(4990);
			}
		}
	}

	@Test
	void thePublicPlanListNeedsALogin() throws Exception {
		mvc.perform(get("/api/v1/billing/plans")).andExpect(status().isUnauthorized());
	}

	@Test
	void theBasicPlanSavesNineteenNinety() throws Exception {
		Session s = trial();
		checkout(s, "BASIC");
		assertThat(jdbc.queryForObject("SELECT monthly_price_cents FROM tenant_plans WHERE tenant_id = ?", Integer.class,
				s.tenant().getId())).isEqualTo(1990);
	}

	@Test
	void anInvalidPlanIs400AndNothingIsCreatedAtTheProvider() throws Exception {
		Session s = trial();
		mvc.perform(post("/api/v1/billing/checkout").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"planKey\":\"GRATIS\"}"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.details[0].path").value("planKey"));
		assertThat(AsaasStub.calls("POST", "/customers")).isEmpty();
	}

	@Test
	void anActiveSubscriptionCannotOpenAnotherCheckout() throws Exception {
		Session s = trial();
		String sub = checkout(s, "BASIC");
		deliver("PAYMENT_CONFIRMED", sub).andExpect(status().isOk());
		mvc.perform(post("/api/v1/billing/checkout").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"planKey\":\"PRO\"}"))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("CONFLICT"));
	}

	@Test
	void aSecondCheckoutCancelsThePreviousProviderSubscription() throws Exception {
		Session s = trial();
		String first = checkout(s, "BASIC");
		String second = checkout(s, "PRO");
		assertThat(second).isNotEqualTo(first);
		assertThat(AsaasStub.calls("DELETE", "/subscriptions/" + first)).hasSize(1);
	}

	@Test
	void aProviderOutageIs503AndKeepsTheSubscriptionUntouched() throws Exception {
		Session s = trial();
		AsaasStub.script("POST", "/customers", 500, "{}");
		mvc.perform(post("/api/v1/billing/checkout").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"planKey\":\"PRO\"}"))
				.andExpect(status().isServiceUnavailable());
		assertThat(jdbc.queryForObject("SELECT plan_key FROM subscriptions WHERE tenant_id = ?", String.class,
				s.tenant().getId())).isEqualTo("BASIC");
		assertThat(jdbc.queryForObject("SELECT gateway_subscription_id FROM subscriptions WHERE tenant_id = ?",
				String.class, s.tenant().getId())).isNull();
	}

	@Test
	void checkoutNeedsALogin() throws Exception {
		mvc.perform(post("/api/v1/billing/checkout").contentType(MediaType.APPLICATION_JSON).content("{\"planKey\":\"BASIC\"}"))
				.andExpect(status().isUnauthorized());
	}

	// ---- webhook ----

	@Test
	void aMissingOrWrongTokenIs401AndNothingChanges() throws Exception {
		Session s = trial();
		String sub = checkout(s, "BASIC");
		webhook("PAYMENT_CONFIRMED", sub, "token-errado").andExpect(status().isUnauthorized());
		webhook("PAYMENT_CONFIRMED", sub, null).andExpect(status().isUnauthorized());
		assertThat(statusOf(s)).isEqualTo("TRIAL");
	}

	@Test
	void aConfirmedPaymentActivatesAndUnlocksWritesAndRepeatingItChangesNothing() throws Exception {
		Session s = trial();
		String sub = checkout(s, "BASIC");
		expireTrial(s);
		mvc.perform(post("/api/v1/appointments").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());

		deliver("PAYMENT_CONFIRMED", sub).andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
		assertThat(statusOf(s)).isEqualTo("ACTIVE");
		Instant end = jdbc.queryForObject("SELECT current_period_end FROM subscriptions WHERE tenant_id = ?",
				java.sql.Timestamp.class, s.tenant().getId()).toInstant();
		// vencimento 2031-01-10 + 1 mês
		assertThat(end).isEqualTo(Instant.parse("2031-02-10T00:00:00Z"));
		mvc.perform(post("/api/v1/appointments").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());

		deliver("PAYMENT_RECEIVED", sub).andExpect(status().isOk());
		deliver("PAYMENT_CONFIRMED", sub).andExpect(status().isOk());
		assertThat(statusOf(s)).isEqualTo("ACTIVE");
		assertThat(jdbc.queryForObject("SELECT current_period_end FROM subscriptions WHERE tenant_id = ?",
				java.sql.Timestamp.class, s.tenant().getId()).toInstant()).isEqualTo(end);
	}

	@Test
	void twoIdenticalEventsAtTheSameTimeEndActiveWithoutError() throws Exception {
		Session s = trial();
		String sub = checkout(s, "BASIC");
		var pool = Executors.newFixedThreadPool(2);
		try {
			List<Callable<Integer>> calls = List.of(
					() -> deliver("PAYMENT_CONFIRMED", sub).andReturn().getResponse().getStatus(),
					() -> deliver("PAYMENT_CONFIRMED", sub).andReturn().getResponse().getStatus());
			var results = pool.invokeAll(calls);
			assertThat(results.get(0).get()).isEqualTo(200);
			assertThat(results.get(1).get()).isEqualTo(200);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(statusOf(s)).isEqualTo("ACTIVE");
	}

	@Test
	void anOverduePaymentGoesPastDueAndACancelledSubscriptionNeverComesBack() throws Exception {
		Session s = trial();
		String sub = checkout(s, "BASIC");
		deliver("PAYMENT_CONFIRMED", sub).andExpect(status().isOk());
		deliver("PAYMENT_OVERDUE", sub).andExpect(status().isOk());
		assertThat(statusOf(s)).isEqualTo("PAST_DUE");
		mvc.perform(post("/api/v1/appointments").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
		mvc.perform(get("/api/v1/billing").header("Authorization", s.bearer())).andExpect(jsonPath("$.readOnly").value(true));

		deliver("PAYMENT_CONFIRMED", sub).andExpect(status().isOk());
		assertThat(statusOf(s)).isEqualTo("ACTIVE");

		deliver("SUBSCRIPTION_DELETED", sub).andExpect(status().isOk());
		assertThat(statusOf(s)).isEqualTo("CANCELLED");
		deliver("PAYMENT_OVERDUE", sub).andExpect(status().isOk());
		deliver("PAYMENT_CONFIRMED", sub).andExpect(status().isOk());
		assertThat(statusOf(s)).isEqualTo("CANCELLED");
		mvc.perform(post("/api/v1/appointments").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
	}

	@Test
	void anUnknownSubscriptionOrAnUnusedEventIs200WithNoEffect() throws Exception {
		deliver("PAYMENT_CONFIRMED", "sub_" + UUID.randomUUID()).andExpect(status().isOk());
		Session s = trial();
		String sub = checkout(s, "BASIC");
		deliver("PAYMENT_CREATED", sub).andExpect(status().isOk());
		assertThat(statusOf(s)).isEqualTo("TRIAL");
		mvc.perform(post("/api/v1/billing/webhook").header("asaas-access-token", WEBHOOK_TOKEN)
				.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
	}

	@Test
	void aSupportSessionIsNeverBlockedByTheSubscription() throws Exception {
		Session s = trial();
		expireTrial(s);
		var support = fx.user();
		fx.makePlatformAdmin(support);
		// o token de suporte é emitido pelo console; aqui basta o pedido real
		String bearer = supportBearer(support, s);
		mvc.perform(post("/api/v1/appointments").header("Authorization", bearer)
				.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
	}

	@Autowired
	com.rhrosa.automation.auth.TokenService tokens;

	private String supportBearer(com.rhrosa.automation.auth.User support, Session s) {
		return "Bearer " + tokens.signSupport(support.getId(), s.tenant().getId(), "teste de cobrança").token();
	}
}
