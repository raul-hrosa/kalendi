package com.rhrosa.automation.automation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.rhrosa.automation.messaging.ChannelInput;
import com.rhrosa.automation.support.AutomationFixtures;
import com.rhrosa.automation.support.AutomationFixtures.Shop;
import com.rhrosa.automation.support.PostgresIT;

/** Painel de automação (spec 7.7): execuções para depuração, módulos da empresa e consumo de mensagens. */
class AutomationPanelIT extends PostgresIT {

	@Autowired
	MockMvc mvc;
	@Autowired
	AutomationFixtures auto;
	@Autowired
	InboundMessages inbound;
	@Autowired
	JdbcTemplate jdbc;

	private ResultActions fetch(Shop shop, String path) throws Exception {
		return mvc.perform(get("/api/v1" + path).header("Authorization", shop.session().bearer()));
	}

	private UUID say(Shop shop, String phone, String text) throws Exception {
		var received = inbound.receive(new InboundMessage(shop.channelId(), phone, new ChannelInput.Text(text),
				UUID.randomUUID().toString()));
		received.processed().get();
		return received.conversationId();
	}

	// ───────────── execuções ─────────────

	@Test
	void listsExecutionsNewestFirstWithContextAndTheirEventsInOrder() throws Exception {
		Shop shop = auto.shop();
		UUID first = say(shop, "+5511900000001", "oi");
		say(shop, "+5511900000001", "sair");
		UUID second = say(shop, "+5511900000002", "oi");

		String body = fetch(shop, "/automation/executions").andExpect(status().isOk())
				.andExpect(jsonPath("$.items", hasSize(2))).andExpect(jsonPath("$.items[0].conversationId")
						.value(second.toString()))
				.andExpect(jsonPath("$.items[0].status").value("ACTIVE"))
				.andExpect(jsonPath("$.items[0].currentStep").value("MAIN_MENU"))
				.andExpect(jsonPath("$.items[0].context").exists()).andExpect(jsonPath("$.items[0].startedAt").isString())
				.andExpect(jsonPath("$.items[0].events[0].fromStep").value(nullValue()))
				.andExpect(jsonPath("$.items[0].events[0].toStep").value("MAIN_MENU"))
				.andExpect(jsonPath("$.items[0].events[0].reason").value("INPUT"))
				.andReturn().getResponse().getContentAsString();
		assertThat(first).isNotEqualTo(second);
		List<String> reasons = JsonPath.read(body, "$.items[1].events[*].reason");
		assertThat(reasons).isNotEmpty();
	}

	@Test
	void filtersByConversationAndHonoursTheLimit() throws Exception {
		Shop shop = auto.shop();
		UUID conversation = say(shop, "+5511900000001", "oi");
		say(shop, "+5511900000002", "oi");
		say(shop, "+5511900000003", "oi");

		fetch(shop, "/automation/executions?conversationId=" + conversation).andExpect(jsonPath("$.items", hasSize(1)))
				.andExpect(jsonPath("$.items[0].conversationId").value(conversation.toString()));
		fetch(shop, "/automation/executions?limit=2").andExpect(jsonPath("$.items", hasSize(2)));
		fetch(shop, "/automation/executions?limit=0").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("limit"));
		fetch(shop, "/automation/executions?limit=101").andExpect(status().isBadRequest());
		fetch(shop, "/automation/executions?conversationId=nao").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("conversationId"));
	}

	@Test
	void executionsOfAnotherCompanyAreInvisible() throws Exception {
		Shop mine = auto.shop();
		Shop theirs = auto.shop();
		UUID foreign = say(theirs, "+5511900000001", "oi");

		fetch(mine, "/automation/executions").andExpect(jsonPath("$.items", hasSize(0)));
		fetch(mine, "/automation/executions?conversationId=" + foreign).andExpect(jsonPath("$.items", hasSize(0)));
	}

	// ───────────── módulos ─────────────

	@Test
	void listsEveryKnownModuleEnabledOnesFirstInMenuOrder() throws Exception {
		Shop shop = auto.shop(false, true); // só dúvidas ligado
		fetch(shop, "/modules").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(2)))
				.andExpect(jsonPath("$.items[0].key").value("faq")).andExpect(jsonPath("$.items[0].enabled").value(true))
				.andExpect(jsonPath("$.items[0].label").value("Perguntas frequentes"))
				.andExpect(jsonPath("$.items[0].sortOrder").value(1))
				.andExpect(jsonPath("$.items[0].adminPages[0].path").value("/faq"))
				.andExpect(jsonPath("$.items[1].key").value("scheduling"))
				.andExpect(jsonPath("$.items[1].enabled").value(false)).andExpect(jsonPath("$.items[1].sortOrder").value(100))
				.andExpect(jsonPath("$.items[1].adminPages", hasSize(2)))
				.andExpect(jsonPath("$.items[1].adminPages[1].path").value("/services"));
	}

	@Test
	void bothEnabledFollowTheirSortOrder() throws Exception {
		Shop shop = auto.shop();
		fetch(shop, "/modules").andExpect(jsonPath("$.items[0].key").value("scheduling"))
				.andExpect(jsonPath("$.items[0].label").value("Agendamento"))
				.andExpect(jsonPath("$.items[1].key").value("faq"));
		jdbc.update("UPDATE tenant_modules SET sort_order = 5 WHERE tenant_id = ? AND module_key = 'scheduling'",
				shop.tenantId());
		jdbc.update("UPDATE tenant_modules SET sort_order = 2 WHERE tenant_id = ? AND module_key = 'faq'",
				shop.tenantId());
		fetch(shop, "/modules").andExpect(jsonPath("$.items[0].key").value("faq"));
	}

	// ───────────── consumo ─────────────

	private void usage(Shop shop, UUID channel, String period, String category, int delivered, int free, int cents) {
		jdbc.update("INSERT INTO usage_counters (tenant_id, channel_account_id, period, category, delivered_count, "
				+ "free_count, estimated_cost_cents, updated_at) VALUES (?, ?, ?, ?::\"BillableCategory\", ?, ?, ?, now())",
				shop.tenantId(), channel, period, category, delivered, free, cents);
	}

	private void plan(Shop shop, int included, int overage, int monthly) {
		jdbc.update("INSERT INTO tenant_plans (tenant_id, plan, monthly_price_cents, included_messages, "
				+ "overage_price_cents, started_at) VALUES (?, 'PROFESSIONAL', ?, ?, ?, current_date)",
				shop.tenantId(), monthly, included, overage);
	}

	@Test
	void sumsTheMonthAcrossChannelsAndCategoriesAgainstThePlan() throws Exception {
		Shop shop = auto.shop();
		UUID whatsapp = auto.channel(shop.tenantId(), "WHATSAPP_CLOUD");
		String month = YearMonth.now(ZoneId.of("America/Sao_Paulo")).toString();
		usage(shop, shop.channelId(), month, "SERVICE", 30, 30, 0);
		usage(shop, whatsapp, month, "SERVICE", 20, 20, 0);
		usage(shop, whatsapp, month, "UTILITY", 60, 0, 900);
		usage(shop, whatsapp, "2020-01", "UTILITY", 999, 0, 99);
		plan(shop, 100, 15, 29_900);

		fetch(shop, "/usage").andExpect(status().isOk()).andExpect(jsonPath("$.period").value(month))
				.andExpect(jsonPath("$.byCategory", hasSize(2)))
				.andExpect(jsonPath("$.byCategory[0].category").value("SERVICE"))
				.andExpect(jsonPath("$.byCategory[0].delivered").value(50))
				.andExpect(jsonPath("$.byCategory[0].free").value(50))
				.andExpect(jsonPath("$.byCategory[1].category").value("UTILITY"))
				.andExpect(jsonPath("$.byCategory[1].estimatedCostCents").value(900))
				.andExpect(jsonPath("$.totals.delivered").value(110)).andExpect(jsonPath("$.totals.free").value(50))
				.andExpect(jsonPath("$.totals.estimatedCostCents").value(900))
				.andExpect(jsonPath("$.plan.plan").value("PROFESSIONAL"))
				.andExpect(jsonPath("$.plan.includedMessages").value(100))
				.andExpect(jsonPath("$.plan.monthlyPriceCents").value(29_900))
				.andExpect(jsonPath("$.overageMessages").value(10)).andExpect(jsonPath("$.overageCents").value(150))
				.andExpect(jsonPath("$.usedPercent").value(110.0));
	}

	@Test
	void anotherMonthIsQueriedByPeriodAndWithinTheFranchiseThereIsNoOverage() throws Exception {
		Shop shop = auto.shop();
		usage(shop, shop.channelId(), "2026-01", "SERVICE", 33, 0, 0);
		plan(shop, 200, 15, 29_900);

		fetch(shop, "/usage?period=2026-01").andExpect(jsonPath("$.period").value("2026-01"))
				.andExpect(jsonPath("$.totals.delivered").value(33)).andExpect(jsonPath("$.overageMessages").value(0))
				.andExpect(jsonPath("$.overageCents").value(0)).andExpect(jsonPath("$.usedPercent").value(16.5));
		fetch(shop, "/usage?period=2026-02").andExpect(jsonPath("$.byCategory", hasSize(0)))
				.andExpect(jsonPath("$.totals.delivered").value(0)).andExpect(jsonPath("$.usedPercent").value(0.0));
	}

	@Test
	void withoutAPlanThereIsNoFranchiseAndNothingToCharge() throws Exception {
		Shop shop = auto.shop();
		usage(shop, shop.channelId(), "2026-01", "SERVICE", 500, 0, 0);

		fetch(shop, "/usage?period=2026-01").andExpect(jsonPath("$.plan").value(nullValue()))
				.andExpect(jsonPath("$.overageMessages").value(0)).andExpect(jsonPath("$.overageCents").value(0))
				.andExpect(jsonPath("$.usedPercent").value(nullValue())).andExpect(jsonPath("$.totals.delivered")
						.value(500));
	}

	@Test
	void rejectsAMalformedPeriod() throws Exception {
		Shop shop = auto.shop();
		for (String bad : new String[] { "2026-13", "2026-1", "janeiro", "2026-00" }) {
			fetch(shop, "/usage?period=" + bad).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.error.details[0].path").value("period"));
		}
	}

	@Test
	void usageOfAnotherCompanyIsInvisible() throws Exception {
		Shop mine = auto.shop();
		Shop theirs = auto.shop();
		usage(theirs, theirs.channelId(), "2026-01", "SERVICE", 77, 0, 0);
		plan(theirs, 10, 5, 100);

		fetch(mine, "/usage?period=2026-01").andExpect(jsonPath("$.totals.delivered").value(0))
				.andExpect(jsonPath("$.plan").value(nullValue()));
	}

	@Test
	void needsALogin() throws Exception {
		mvc.perform(get("/api/v1/usage")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/v1/modules")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/v1/automation/executions")).andExpect(status().isUnauthorized());
	}
}
