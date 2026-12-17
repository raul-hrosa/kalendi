package com.rhrosa.automation.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.rhrosa.automation.auth.TokenService;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.catalog.Feature;
import com.rhrosa.automation.support.AsaasStub;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.support.PostgresIT;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Itens da assinatura: preço contratado, troca de plano e de complementos, vigência por data, histórico e recursos. */
class SubscriptionChangeIT extends PostgresIT {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String WEBHOOK_TOKEN = "test-asaas-webhook-token";

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	TokenService tokens;
	@Autowired
	Entitlements entitlements;

	@BeforeEach
	void catalog() {
		AsaasStub.reset();
		jdbc.update("DELETE FROM plan_addons WHERE plan_key IN ('ITBAS', 'ITPRO')");
		jdbc.update("DELETE FROM plan_features WHERE plan_key IN ('ITBAS', 'ITPRO')");
		jdbc.update("DELETE FROM addon_features WHERE addon_key IN ('ITVID', 'ITWA', 'ITOFF')");
		plan("ITBAS", "Teste Básico", 1990, 1);
		plan("ITPRO", "Teste Pro", 4990, 2);
		addon("ITVID", "Teste Vídeo", 990, true);
		addon("ITWA", "Teste Zap", 500, true);
		addon("ITOFF", "Teste Desligado", 700, false);
		jdbc.update("INSERT INTO plan_features (plan_key, feature_key, quota) VALUES ('ITPRO', 'WHATSAPP_MESSAGES', 300)");
		jdbc.update("INSERT INTO addon_features (addon_key, feature_key, quota) VALUES ('ITVID', 'VIDEO_ROOM', NULL), "
				+ "('ITWA', 'WHATSAPP_MESSAGES', 100)");
		jdbc.update("INSERT INTO plan_addons (plan_key, addon_key) VALUES ('ITBAS', 'ITVID'), ('ITBAS', 'ITOFF'), "
				+ "('ITPRO', 'ITVID'), ('ITPRO', 'ITWA')");
	}

	private void plan(String key, String name, int price, int sort) {
		jdbc.update("INSERT INTO plans (key, name, monthly_price_cents, active, sort_order) VALUES (?, ?, ?, true, ?) "
				+ "ON CONFLICT (key) DO UPDATE SET name = EXCLUDED.name, monthly_price_cents = EXCLUDED.monthly_price_cents, "
				+ "active = true", key, name, price, 100 + sort);
	}

	private void addon(String key, String name, int price, boolean active) {
		jdbc.update("INSERT INTO addons (key, name, monthly_price_cents, active, sort_order) VALUES (?, ?, ?, ?, 100) "
				+ "ON CONFLICT (key) DO UPDATE SET name = EXCLUDED.name, monthly_price_cents = EXCLUDED.monthly_price_cents, "
				+ "active = EXCLUDED.active", key, name, price, active);
	}

	private record Sub(Session session, UUID tenantId, String gatewayId) {
	}

	/** Assinatura ativa, paga até daqui a 20 dias, com o plano ITBAS contratado a R$ 19,90. */
	private Sub active() {
		Session s = fx.sessionWithSettings();
		UUID tenant = s.tenant().getId();
		String gateway = "sub_it_" + UUID.randomUUID().toString().substring(0, 8);
		jdbc.update("INSERT INTO subscriptions (tenant_id, plan_key, status, trial_ends_at, gateway_customer_id, "
				+ "gateway_subscription_id, current_period_end, updated_at) VALUES (?, 'ITBAS', 'ACTIVE', now(), 'cus_it', ?, "
				+ "now() + interval '20 days', now())", tenant, gateway);
		jdbc.update("INSERT INTO subscription_items (id, tenant_id, kind, item_key, price_cents, starts_at) "
				+ "VALUES (gen_random_uuid(), ?, 'PLAN', 'ITBAS', 1990, now() - interval '10 days')", tenant);
		return new Sub(s, tenant, gateway);
	}

	private Sub trial() {
		Session s = fx.sessionWithSettings();
		UUID tenant = s.tenant().getId();
		jdbc.update("INSERT INTO subscriptions (tenant_id, plan_key, trial_ends_at, updated_at) VALUES (?, 'ITBAS', "
				+ "now() + interval '14 days', now())", tenant);
		jdbc.update("INSERT INTO subscription_items (id, tenant_id, kind, item_key, price_cents, starts_at) "
				+ "VALUES (gen_random_uuid(), ?, 'PLAN', 'ITBAS', 1990, now())", tenant);
		return new Sub(s, tenant, null);
	}

	private MvcResult change(Sub sub, String body) throws Exception {
		return mvc.perform(put("/api/v1/billing/subscription").header("Authorization", sub.session().bearer())
				.contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
	}

	private JsonNode changed(Sub sub, String body) throws Exception {
		MvcResult r = change(sub, body);
		assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
		return JSON.readTree(r.getResponse().getContentAsString());
	}

	private JsonNode view(Sub sub) throws Exception {
		return JSON.readTree(mvc.perform(get("/api/v1/billing").header("Authorization", sub.session().bearer()))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
	}

	private static JsonNode item(JsonNode view, String key) {
		for (JsonNode i : view.path("items")) {
			if (key.equals(i.path("key").asString())) {
				return i;
			}
		}
		return null;
	}

	private int events(UUID tenant, String type) {
		return jdbc.queryForObject("SELECT count(*) FROM subscription_events WHERE tenant_id = ? AND type = ?",
				Integer.class, tenant, type);
	}

	private static String select(String plan, String... addons) {
		StringBuilder b = new StringBuilder("{\"planKey\":\"").append(plan).append("\",\"addonKeys\":[");
		for (int i = 0; i < addons.length; i++) {
			b.append(i == 0 ? "" : ",").append('"').append(addons[i]).append('"');
		}
		return b.append("]}").toString();
	}

	// ---- checkout com complementos ----

	@Test
	void checkoutWithAnAddonChargesTheTotalAndRecordsTheItems() throws Exception {
		Sub sub = trial();
		mvc.perform(post("/api/v1/billing/checkout").header("Authorization", sub.session().bearer())
				.contentType(MediaType.APPLICATION_JSON).content(select("ITBAS", "ITVID"))).andExpect(status().isCreated());
		String sent = AsaasStub.calls("POST", "/subscriptions").get(0).body();
		assertThat(sent).contains("29.8").contains("Teste Básico + Teste Vídeo");

		JsonNode v = view(sub);
		assertThat(v.path("monthlyTotalCents").asInt()).isEqualTo(2980);
		assertThat(v.path("planKey").asString()).isEqualTo("ITBAS");
		assertThat(item(v, "ITVID").path("priceCents").asInt()).isEqualTo(990);
		assertThat(v.path("features").findValuesAsString("key")).contains("VIDEO_ROOM");
		assertThat(events(sub.tenantId(), "plan_selected")).isEqualTo(1);
	}

	@Test
	void anAddonThePlanDoesNotAcceptOrThatIsOffOrRepeatedIs400AtItsPosition() throws Exception {
		Sub sub = trial();
		for (String[] c : new String[][] { { "[\"ITWA\"]", "addonKeys[0]" }, { "[\"ITOFF\"]", "addonKeys[0]" },
				{ "[\"ITVID\",\"ITVID\"]", "addonKeys[1]" }, { "[\"NAO_EXISTE\"]", "addonKeys[0]" } }) {
			mvc.perform(post("/api/v1/billing/checkout").header("Authorization", sub.session().bearer())
					.contentType(MediaType.APPLICATION_JSON).content("{\"planKey\":\"ITBAS\",\"addonKeys\":" + c[0] + "}"))
					.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.details[0].path").value(c[1]));
		}
		assertThat(AsaasStub.calls("POST", "/customers")).isEmpty();
	}

	// ---- troca numa assinatura ativa ----

	@Test
	void addingAnAddonValesNowAndUpdatesOnlyTheFutureChargesAtTheProvider() throws Exception {
		Sub sub = active();
		JsonNode v = changed(sub, select("ITBAS", "ITVID"));
		assertThat(v.path("monthlyTotalCents").asInt()).isEqualTo(2980);
		assertThat(item(v, "ITVID").path("endsAt").isNull()).isTrue();
		assertThat(Instant.parse(item(v, "ITVID").path("startsAt").asString())).isBeforeOrEqualTo(Instant.now());
		assertThat(v.path("features").findValuesAsString("key")).contains("VIDEO_ROOM");

		var calls = AsaasStub.calls("PUT", "/subscriptions/" + sub.gatewayId());
		assertThat(calls).hasSize(1);
		assertThat(calls.get(0).body()).contains("29.8").contains("\"updatePendingPayments\":false");
		assertThat(events(sub.tenantId(), "addon_added")).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE tenant_id = ? AND action = 'subscription.changed'",
				Integer.class, sub.tenantId())).isEqualTo(1);
	}

	@Test
	void removingAnAddonKeepsItUntilThePeriodEndsAndLowersTheNextCharge() throws Exception {
		Sub sub = active();
		changed(sub, select("ITBAS", "ITVID"));
		JsonNode v = changed(sub, select("ITBAS"));
		assertThat(item(v, "ITVID").path("endsAt").isNull()).isFalse();
		assertThat(v.path("monthlyTotalCents").asInt()).isEqualTo(1990);
		assertThat(v.path("features").findValuesAsString("key")).contains("VIDEO_ROOM");
		assertThat(entitlements.has(sub.tenantId(), Feature.VIDEO_ROOM)).isTrue();
		assertThat(AsaasStub.calls("PUT", "/subscriptions/" + sub.gatewayId()).get(1).body()).contains("19.9");

		// Chegou o fim do período pago: o complemento deixa de valer sem nenhuma tarefa rodando.
		jdbc.update("UPDATE subscription_items SET ends_at = now() - interval '1 minute' WHERE tenant_id = ? AND item_key = 'ITVID'",
				sub.tenantId());
		assertThat(entitlements.has(sub.tenantId(), Feature.VIDEO_ROOM)).isFalse();
		assertThat(view(sub).path("items").findValuesAsString("key")).doesNotContain("ITVID");
		assertThat(events(sub.tenantId(), "addon_removed")).isEqualTo(1);
	}

	@Test
	void wantingTheAddonBackBeforeThePeriodEndsUndoesTheRemoval() throws Exception {
		Sub sub = active();
		changed(sub, select("ITBAS", "ITVID"));
		changed(sub, select("ITBAS"));
		JsonNode v = changed(sub, select("ITBAS", "ITVID"));
		assertThat(item(v, "ITVID").path("endsAt").isNull()).isTrue();
		assertThat(v.path("monthlyTotalCents").asInt()).isEqualTo(2980);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM subscription_items WHERE tenant_id = ? AND item_key = 'ITVID'",
				Integer.class, sub.tenantId())).isEqualTo(1);
	}

	@Test
	void anUpgradeIsImmediateAndADowngradeWaitsForThePeriodEndAndCanBeUndone() throws Exception {
		Sub sub = active();
		JsonNode up = changed(sub, select("ITPRO"));
		assertThat(up.path("planKey").asString()).isEqualTo("ITPRO");
		assertThat(up.path("monthlyTotalCents").asInt()).isEqualTo(4990);
		assertThat(up.path("features").findValuesAsString("key")).contains("WHATSAPP_MESSAGES");
		assertThat(AsaasStub.calls("PUT", "/subscriptions/" + sub.gatewayId()).get(0).body()).contains("49.9");

		JsonNode down = changed(sub, select("ITBAS"));
		assertThat(down.path("planKey").asString()).isEqualTo("ITPRO");
		assertThat(down.path("monthlyTotalCents").asInt()).isEqualTo(1990);
		JsonNode scheduled = item(down, "ITBAS");
		assertThat(Instant.parse(scheduled.path("startsAt").asString())).isAfter(Instant.now());
		assertThat(item(down, "ITPRO").path("endsAt").isNull()).isFalse();
		assertThat(down.path("features").findValuesAsString("key")).contains("WHATSAPP_MESSAGES");

		JsonNode undone = changed(sub, select("ITPRO"));
		assertThat(undone.path("monthlyTotalCents").asInt()).isEqualTo(4990);
		assertThat(item(undone, "ITBAS")).isNull();
		assertThat(item(undone, "ITPRO").path("endsAt").isNull()).isTrue();
	}

	@Test
	void aScheduledDowngradeTakesOverByDateWhenThePeriodEnds() throws Exception {
		Sub sub = active();
		changed(sub, select("ITPRO"));
		changed(sub, select("ITBAS"));
		jdbc.update("UPDATE subscription_items SET ends_at = now() - interval '1 minute' WHERE tenant_id = ? AND item_key = 'ITPRO'",
				sub.tenantId());
		jdbc.update("UPDATE subscription_items SET starts_at = now() - interval '1 minute' WHERE tenant_id = ? AND item_key = 'ITBAS' "
				+ "AND starts_at > now()", sub.tenantId());
		JsonNode v = view(sub);
		assertThat(v.path("planKey").asString()).isEqualTo("ITBAS");
		assertThat(v.path("features")).isEmpty();
		assertThat(entitlements.quota(sub.tenantId(), Feature.WHATSAPP_MESSAGES)).isZero();
	}

	@Test
	void theContractedPriceStaysEvenIfTheCatalogPriceChanges() throws Exception {
		Sub sub = active();
		jdbc.update("UPDATE plans SET monthly_price_cents = 2990 WHERE key = 'ITBAS'");
		JsonNode v = changed(sub, select("ITBAS", "ITVID"));
		assertThat(item(v, "ITBAS").path("priceCents").asInt()).isEqualTo(1990);
		assertThat(v.path("monthlyTotalCents").asInt()).isEqualTo(2980);
	}

	@Test
	void theSameChoiceAgainDoesNotCallTheProviderNorLeaveAFact() throws Exception {
		Sub sub = active();
		changed(sub, select("ITBAS"));
		assertThat(AsaasStub.calls("PUT", "/subscriptions/")).isEmpty();
		assertThat(events(sub.tenantId(), "plan_changed")).isZero();
		assertThat(events(sub.tenantId(), "addon_added")).isZero();
	}

	@Test
	void aProviderFailureLeavesEverythingAsItWas() throws Exception {
		Sub sub = active();
		AsaasStub.script("PUT", "/subscriptions/", 500, "{}");
		MvcResult r = change(sub, select("ITBAS", "ITVID"));
		assertThat(r.getResponse().getStatus()).isEqualTo(503);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM subscription_items WHERE tenant_id = ?", Integer.class,
				sub.tenantId())).isEqualTo(1);
		assertThat(events(sub.tenantId(), "addon_added")).isZero();
		assertThat(view(sub).path("monthlyTotalCents").asInt()).isEqualTo(1990);
	}

	@Test
	void onlyAnActiveSubscriptionCanChangeAndTheChoiceIsValidated() throws Exception {
		Sub t = trial();
		assertThat(change(t, select("ITBAS", "ITVID")).getResponse().getStatus()).isEqualTo(409);
		Sub a = active();
		jdbc.update("UPDATE subscriptions SET status = 'PAST_DUE' WHERE tenant_id = ?", a.tenantId());
		assertThat(change(a, select("ITPRO")).getResponse().getStatus()).isEqualTo(409);
		jdbc.update("UPDATE subscriptions SET status = 'ACTIVE' WHERE tenant_id = ?", a.tenantId());
		assertThat(change(a, select("NAO_EXISTE")).getResponse().getStatus()).isEqualTo(400);
		assertThat(change(a, select("ITBAS", "ITWA")).getResponse().getStatus()).isEqualTo(400);
		assertThat(AsaasStub.calls("PUT", "/subscriptions/")).isEmpty();
	}

	@Test
	void changingNeedsALogin() throws Exception {
		mvc.perform(put("/api/v1/billing/subscription").contentType(MediaType.APPLICATION_JSON).content(select("ITBAS")))
				.andExpect(status().isUnauthorized());
	}

	// ---- recursos ----

	@Test
	void theEntitlementsSumThePlanAndTheAddonsActiveNow() throws Exception {
		Sub sub = active();
		changed(sub, select("ITPRO", "ITVID", "ITWA"));
		assertThat(entitlements.quota(sub.tenantId(), Feature.WHATSAPP_MESSAGES)).isEqualTo(400);
		assertThat(entitlements.has(sub.tenantId(), Feature.VIDEO_ROOM)).isTrue();
		assertThat(entitlements.quota(sub.tenantId(), Feature.VIDEO_ROOM)).isZero();
	}

	@Test
	void aCompanyWithoutItemsHasNoEntitlements() {
		Session s = fx.sessionWithSettings();
		assertThat(entitlements.granted(s.tenant().getId())).isEmpty();
		assertThat(entitlements.has(s.tenant().getId(), Feature.VIDEO_ROOM)).isFalse();
	}

	// ---- histórico ----

	private MvcResult webhook(String event, String gatewayId) throws Exception {
		String body = event.equals("SUBSCRIPTION_DELETED")
				? "{\"event\":\"" + event + "\",\"subscription\":{\"id\":\"" + gatewayId + "\"}}"
				: "{\"event\":\"" + event + "\",\"payment\":{\"subscription\":\"" + gatewayId + "\",\"dueDate\":\"2031-01-10\"}}";
		return mvc.perform(post("/api/v1/billing/webhook").header("asaas-access-token", WEBHOOK_TOKEN)
				.contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
	}

	@Test
	void providerEventsLeaveOneFactEachTimeTheStateReallyChanges() throws Exception {
		Sub sub = active();
		webhook("PAYMENT_CONFIRMED", sub.gatewayId());
		webhook("PAYMENT_CONFIRMED", sub.gatewayId());
		assertThat(events(sub.tenantId(), "payment_confirmed")).isEqualTo(1);
		webhook("PAYMENT_OVERDUE", sub.gatewayId());
		webhook("PAYMENT_OVERDUE", sub.gatewayId());
		assertThat(events(sub.tenantId(), "payment_overdue")).isEqualTo(1);
		webhook("SUBSCRIPTION_DELETED", sub.gatewayId());
		assertThat(events(sub.tenantId(), "cancelled")).isEqualTo(1);
	}

	@Test
	void theConsoleReadsTheHistoryButACompanyAdminCannot() throws Exception {
		Sub sub = active();
		changed(sub, select("ITBAS", "ITVID"));
		User op = fx.user();
		fx.makePlatformAdmin(op);
		String operator = "Bearer " + tokens.sign(op.getId(), null).token();
		String url = "/api/v1/platform/tenants/" + sub.tenantId() + "/subscription-history";
		JsonNode events = JSON.readTree(mvc.perform(get(url).header("Authorization", operator)
				.header("Origin", "http://localhost:3000")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString());
		assertThat(events.findValuesAsString("type")).contains("addon_added");
		assertThat(events.path(0).path("createdAt").asString()).isNotBlank();

		mvc.perform(get(url).header("Authorization", sub.session().bearer()).header("Origin", "http://localhost:3000"))
				.andExpect(status().isForbidden());
		mvc.perform(get("/api/v1/platform/tenants/" + UUID.randomUUID() + "/subscription-history")
				.header("Authorization", operator).header("Origin", "http://localhost:3000"))
				.andExpect(status().isNotFound());
	}
}
