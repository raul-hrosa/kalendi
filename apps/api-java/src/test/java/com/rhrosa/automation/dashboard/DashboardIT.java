package com.rhrosa.automation.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.rhrosa.automation.support.AutomationFixtures;
import com.rhrosa.automation.support.AutomationFixtures.Shop;
import com.rhrosa.automation.support.PostgresIT;

/** Dashboard da empresa (spec 7.8): núcleo + módulos ligados, período, funil e listas. */
class DashboardIT extends PostgresIT {

	@Autowired
	MockMvc mvc;
	@Autowired
	AutomationFixtures auto;
	@Autowired
	JdbcTemplate jdbc;

	private ResultActions fetch(Shop shop, String path) throws Exception {
		return mvc.perform(get("/api/v1/dashboard" + path).header("Authorization", shop.session().bearer()));
	}

	private UUID contact(Shop shop, String phone) {
		return jdbc.queryForObject("INSERT INTO contacts (id, tenant_id, name, phone, updated_at) VALUES "
				+ "(gen_random_uuid(), ?, ?, ?, now()) RETURNING id", UUID.class, shop.tenantId(), "Paciente " + phone,
				phone);
	}

	/** Uma conversa criada há {@code daysAgo} dias, no estado pedido. */
	private UUID conversation(Shop shop, UUID contact, double daysAgo, String status, String mode, boolean handedOff) {
		return jdbc.queryForObject("INSERT INTO conversations (id, tenant_id, contact_id, channel_account_id, status, "
				+ "mode, handed_off_at, closed_at, created_at, last_message_at, updated_at) VALUES (gen_random_uuid(), "
				+ "?, ?, ?, ?::\"ConversationStatus\", ?::\"ConversationMode\", "
				+ "CASE WHEN ? THEN now() END, CASE WHEN ? = 'CLOSED' THEN now() END, "
				+ "now() - (? || ' days')::interval, now() - (? || ' days')::interval, now()) RETURNING id",
				UUID.class, shop.tenantId(), contact, shop.channelId(), status, mode, handedOff, status,
				String.valueOf(daysAgo), String.valueOf(daysAgo));
	}

	private UUID execution(Shop shop, UUID conversation, String step, String status, double startedDaysAgo) {
		UUID flow = jdbc.queryForObject("SELECT id FROM automation_flows WHERE tenant_id = ? LIMIT 1", UUID.class,
				shop.tenantId());
		return jdbc.queryForObject("INSERT INTO automation_executions (id, tenant_id, flow_id, conversation_id, "
				+ "current_step, status, expires_at, started_at, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, ?, "
				+ "?::\"ExecutionStatus\", now() + interval '1 hour', now() - (? || ' days')::interval, now()) "
				+ "RETURNING id", UUID.class, shop.tenantId(), flow, conversation, step, status,
				String.valueOf(startedDaysAgo));
	}

	/** Um evento de chegada a uma etapa, {@code minutesAfterStart} minutos depois de a execução começar. */
	private void reached(Shop shop, UUID execution, UUID conversation, String step, int minutesAfterStart) {
		jdbc.update("INSERT INTO automation_events (id, tenant_id, execution_id, conversation_id, to_step, reason, "
				+ "created_at) SELECT gen_random_uuid(), ?, id, ?, ?, 'INPUT', started_at + (? || ' minutes')::interval "
				+ "FROM automation_executions WHERE id = ?", shop.tenantId(), conversation, step,
				String.valueOf(minutesAfterStart), execution);
	}

	private void outcome(Shop shop, UUID conversation, String type, UUID ref) {
		jdbc.update("INSERT INTO conversation_outcomes (id, tenant_id, conversation_id, module_key, type, ref_id) "
				+ "VALUES (gen_random_uuid(), ?, ?, ?, ?, ?)", shop.tenantId(), conversation,
				type.startsWith("faq") ? "faq" : "scheduling", type, ref);
	}

	// ───────────── período ─────────────

	@Test
	void defaultsToThirtyDaysAndRejectsAnythingElse() throws Exception {
		Shop shop = auto.shop();
		fetch(shop, "/overview").andExpect(status().isOk()).andExpect(jsonPath("$.period").value("30d"));
		fetch(shop, "/overview?period=7d").andExpect(jsonPath("$.period").value("7d"));
		fetch(shop, "/overview?period=90d").andExpect(jsonPath("$.period").value("90d"));
		fetch(shop, "/overview?period=1y").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("period"));
		fetch(shop, "/widgets?period=nada").andExpect(status().isBadRequest());
	}

	// ───────────── overview ─────────────

	@Test
	void overviewCountsConversationsAndAutomationInThePeriod() throws Exception {
		Shop shop = auto.shop();
		UUID a = contact(shop, "+5511900000001");
		UUID b = contact(shop, "+5511900000002");
		UUID c = contact(shop, "+5511900000003");
		conversation(shop, a, 1, "OPEN", "BOT", false);
		conversation(shop, b, 2, "OPEN", "HUMAN", true);
		conversation(shop, c, 3, "CLOSED", "BOT", false); // encerrada sem humano
		conversation(shop, a, 4, "CLOSED", "HUMAN", true); // encerrada com humano
		conversation(shop, b, 40, "CLOSED", "BOT", false); // fora dos 30 dias (criada), mas fechada agora

		fetch(shop, "/overview?period=30d").andExpect(status().isOk()).andExpect(jsonPath("$.conversations").value(4))
				.andExpect(jsonPath("$.openConversations").value(2)).andExpect(jsonPath("$.waitingHuman").value(1))
				.andExpect(jsonPath("$.automationRate").value(2.0 / 3.0))
				.andExpect(jsonPath("$.conversationsWithOutcome").value(0))
				.andExpect(jsonPath("$.botAppointments").value(0))
				.andExpect(jsonPath("$.upcomingAppointments").value(0))
				.andExpect(jsonPath("$.medianMinutesToBook").value(nullValue()));
		fetch(shop, "/overview?period=7d").andExpect(jsonPath("$.conversations").value(4));
		fetch(shop, "/overview?period=90d").andExpect(jsonPath("$.conversations").value(5));
	}

	@Test
	void automationRateIsNullWithoutClosedConversations() throws Exception {
		Shop shop = auto.shop();
		conversation(shop, contact(shop, "+5511900000001"), 1, "OPEN", "BOT", false);
		fetch(shop, "/overview").andExpect(jsonPath("$.automationRate").value(nullValue()));
	}

	@Test
	void schedulingNumbersAreNullWhenTheModuleIsOff() throws Exception {
		Shop shop = auto.shop(false, true);
		fetch(shop, "/overview").andExpect(status().isOk()).andExpect(jsonPath("$.botAppointments").value(nullValue()))
				.andExpect(jsonPath("$.upcomingAppointments").value(nullValue()))
				.andExpect(jsonPath("$.medianMinutesToBook").value(nullValue()));
	}

	@Test
	void medianTimeToBookIsTheMiddleOfTheMinutes() throws Exception {
		Shop shop = auto.shop();
		for (int minutes : new int[] { 2, 4, 10, 20 }) { // mediana (4 + 10) / 2 = 7
			UUID conv = conversation(shop, contact(shop, "+551190000" + minutes + "00"), 1, "CLOSED", "BOT", false);
			UUID ex = execution(shop, conv, "scheduling.COMPLETED", "COMPLETED", 1);
			reached(shop, ex, conv, "scheduling.COMPLETED", minutes);
		}
		fetch(shop, "/overview").andExpect(jsonPath("$.medianMinutesToBook").value(7.0));
	}

	@Test
	void countsBotAppointmentsAndUpcomingOnes() throws Exception {
		Shop shop = auto.shop();
		UUID ct = contact(shop, "+5511900000001");
		for (int i = 0; i < 3; i++) {
			jdbc.update("INSERT INTO appointments (id, tenant_id, contact_id, service_id, source, scheduled_at, ends_at, "
					+ "status, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, ?::\"AppointmentSource\", "
					+ "now() + (? || ' days')::interval, now() + (? || ' days')::interval + interval '30 minutes', "
					+ "'CONFIRMED', now())", shop.tenantId(), ct, shop.serviceId(), i < 2 ? "BOT" : "ADMIN",
					String.valueOf(i + 1), String.valueOf(i + 1));
		}
		fetch(shop, "/overview").andExpect(jsonPath("$.botAppointments").value(2))
				.andExpect(jsonPath("$.upcomingAppointments").value(3));
		fetch(shop, "/upcoming-appointments").andExpect(jsonPath("$.items", hasSize(3)))
				.andExpect(jsonPath("$.items[0].contact.phone").value("+5511900000001"));
	}

	// ───────────── funil ─────────────

	@Test
	void theFunnelCountsExecutionsByFurthestStepAndFindsTheBiggestLoss() throws Exception {
		Shop shop = auto.shop();
		String[] path = { "scheduling.SERVICE_SELECTION", "scheduling.DATE_SELECTION", "scheduling.TIME_SELECTION",
				"scheduling.CUSTOMER_NAME", "scheduling.CONFIRMATION", "scheduling.COMPLETED" };
		// 6 começaram, 5 escolheram o serviço, 4 o dia, 2 o horário, 2 confirmaram, 1 concluiu
		int n = 0;
		for (int last : new int[] { 0, 1, 2, 3, 4, 5 }) {
			UUID conv = conversation(shop, contact(shop, "+55119100000" + n++), 1, "CLOSED", "BOT", false);
			UUID ex = execution(shop, conv, path[last], last == 5 ? "COMPLETED" : "EXPIRED", 1);
			for (int i = 0; i <= last; i++) {
				reached(shop, ex, conv, path[i], i);
			}
		}

		String body = fetch(shop, "/funnel").andExpect(status().isOk()).andExpect(jsonPath("$.steps", hasSize(6)))
				.andReturn().getResponse().getContentAsString();
		List<Integer> counts = JsonPath.read(body, "$.steps[*].count");
		// SERVICE_SELECTION: 6, DATE: 5, TIME: 4, (CUSTOMER_NAME|CONFIRMATION): 3, CONFIRMATION: 2, COMPLETED: 1
		assertThat(counts).containsExactly(6, 5, 4, 3, 2, 1);
		List<String> keys = JsonPath.read(body, "$.steps[*].key");
		assertThat(keys).containsExactly("started", "service", "day", "time", "confirmation", "completed");
		assertThat((Object) JsonPath.read(body, "$.steps[0].conversionFromPrevious")).isNull();
		assertThat((Object) JsonPath.read(body, "$.steps[0].lossFromPrevious")).isEqualTo(0);
		assertThat(((Number) JsonPath.read(body, "$.steps[1].conversionFromPrevious")).doubleValue())
				.isEqualTo(5.0 / 6.0);
		assertThat((Object) JsonPath.read(body, "$.steps[1].lossFromPrevious")).isEqualTo(1);
		assertThat((String) JsonPath.read(body, "$.steps[1].label")).startsWith("Escolheram");
		// todas as perdas são 1; a primeira com perda vence
		assertThat((String) JsonPath.read(body, "$.biggestLossStep")).isEqualTo("service");
		// abandono: execuções EXPIRED, pela última etapa
		List<Map<String, Object>> abandonment = JsonPath.read(body, "$.abandonment");
		assertThat(abandonment).hasSize(5);
		assertThat(abandonment).allSatisfy(a -> assertThat(a.get("count")).isEqualTo(1));
	}

	@Test
	void anEmptyFunnelHasZeroesAndNoBiggestLoss() throws Exception {
		Shop shop = auto.shop();
		fetch(shop, "/funnel").andExpect(jsonPath("$.steps", hasSize(6))).andExpect(jsonPath("$.steps[0].count").value(0))
				.andExpect(jsonPath("$.biggestLossStep").value(nullValue()))
				.andExpect(jsonPath("$.abandonment", hasSize(0)))
				.andExpect(jsonPath("$.medianMinutesToBook").value(nullValue()));
	}

	// ───────────── listas ─────────────

	@Test
	void recentConversationsAreTheTenNewest() throws Exception {
		Shop shop = auto.shop();
		for (int i = 0; i < 12; i++) {
			conversation(shop, contact(shop, "+551192000000" + String.format("%02d", i)), i + 1, "OPEN", "BOT", false);
		}
		fetch(shop, "/recent-conversations").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(10)))
				.andExpect(jsonPath("$.items[0].contact.phone").value("+55119200000000"));
	}

	// ───────────── widgets ─────────────

	@Test
	void widgetsListTheCoreFirstThenEachEnabledModuleInMenuOrder() throws Exception {
		Shop shop = auto.shop();
		String body = fetch(shop, "/widgets").andExpect(status().isOk()).andExpect(jsonPath("$.timezone")
				.value("America/Sao_Paulo")).andExpect(jsonPath("$.period").value("30d")).andReturn().getResponse()
				.getContentAsString();
		List<String> keys = JsonPath.read(body, "$.widgets[*].key");
		assertThat(keys).containsExactly("core.conversations", "core.open", "core.waiting_human",
				"core.automation_rate", "core.with_outcome", "core.conversations_per_day", "core.recent_conversations",
				"scheduling.bot_appointments", "scheduling.upcoming", "scheduling.time_to_book", "scheduling.funnel",
				"scheduling.appointments_per_day", "scheduling.upcoming_appointments", "faq.answered",
				"faq.unanswered", "faq.top_questions");
		List<String> kinds = JsonPath.read(body, "$.widgets[*].kind");
		assertThat(kinds).containsExactly("kpi", "kpi", "kpi", "kpi", "kpi", "timeseries", "list", "kpi", "kpi", "kpi",
				"funnel", "timeseries", "list", "kpi", "kpi", "list");
	}

	@Test
	void widgetsOfADisabledModuleDisappear() throws Exception {
		Shop shop = auto.shop(false, true);
		List<String> keys = JsonPath.read(fetch(shop, "/widgets").andReturn().getResponse().getContentAsString(),
				"$.widgets[*].key");
		assertThat(keys).noneMatch(k -> k.startsWith("scheduling.")).anyMatch(k -> k.startsWith("faq."));
	}

	@Test
	void theConversationsPerDaySeriesHasOnePointPerLocalDayWithZeroes() throws Exception {
		Shop shop = auto.shop();
		conversation(shop, contact(shop, "+5511900000001"), 0.01, "OPEN", "BOT", false);
		String body = fetch(shop, "/widgets?period=7d").andReturn().getResponse().getContentAsString();
		List<Integer> values = JsonPath.read(body,
				"$.widgets[?(@.key=='core.conversations_per_day')].series[0].points[*].value");
		assertThat(values.size()).isBetween(7, 9);
		assertThat(values.stream().mapToInt(Integer::intValue).sum()).isEqualTo(1);
		assertThat(values.stream().filter(v -> v == 0).count()).isGreaterThanOrEqualTo(values.size() - 1);
	}

	@Test
	void outcomesAndFaqWidgetsReflectTheOutcomesOfThePeriod() throws Exception {
		Shop shop = auto.shop();
		UUID conv = conversation(shop, contact(shop, "+5511900000001"), 1, "CLOSED", "BOT", false);
		UUID faq = jdbc.queryForObject("SELECT id FROM faq_entries WHERE tenant_id = ? LIMIT 1", UUID.class,
				shop.tenantId());
		outcome(shop, conv, "faq.answered", faq);
		outcome(shop, conv, "faq.answered", faq);
		outcome(shop, conv, "faq.unanswered", null);
		outcome(shop, conv, "appointment.created", null);

		String body = fetch(shop, "/widgets").andReturn().getResponse().getContentAsString();
		assertThat((Integer) one(body, "core.with_outcome", "value")).isEqualTo(1);
		List<Map<String, Object>> breakdown = JsonPath.read(body,
				"$.widgets[?(@.key=='core.with_outcome')].breakdown[*]");
		assertThat(breakdown).extracting(m -> m.get("key"))
				.containsExactlyInAnyOrder("faq.answered", "faq.unanswered", "appointment.created");
		assertThat((Integer) one(body, "faq.answered", "value")).isEqualTo(2);
		assertThat((Integer) one(body, "faq.unanswered", "value")).isEqualTo(1);
		List<Map<String, Object>> top = JsonPath.read(body, "$.widgets[?(@.key=='faq.top_questions')].items[*]");
		assertThat(top).hasSize(1);
		assertThat(top.get(0).get("badge")).isEqualTo("2 vezes");
		assertThat(top.get(0).get("href")).isEqualTo("/faq");
	}

	private Object one(String body, String key, String field) {
		List<Object> found = JsonPath.read(body, "$.widgets[?(@.key=='" + key + "')]." + field);
		return found.get(0);
	}

	// ───────────── isolamento e acesso ─────────────

	@Test
	void aCompanyNeverSeesAnotherCompanysNumbers() throws Exception {
		Shop mine = auto.shop();
		Shop theirs = auto.shop();
		UUID conv = conversation(theirs, contact(theirs, "+5511900000001"), 1, "OPEN", "HUMAN", true);
		outcome(theirs, conv, "faq.unanswered", null);

		fetch(mine, "/overview").andExpect(jsonPath("$.conversations").value(0))
				.andExpect(jsonPath("$.waitingHuman").value(0)).andExpect(jsonPath("$.conversationsWithOutcome").value(0));
		fetch(mine, "/recent-conversations").andExpect(jsonPath("$.items", hasSize(0)));
	}

	@Test
	void needsALogin() throws Exception {
		mvc.perform(get("/api/v1/dashboard/overview")).andExpect(status().isUnauthorized());
	}
}
