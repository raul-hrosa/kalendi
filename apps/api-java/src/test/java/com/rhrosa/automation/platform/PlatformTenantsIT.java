package com.rhrosa.automation.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

class PlatformTenantsIT extends PostgresIT {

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

	private MvcResult patchRaw(String path, String body) throws Exception {
		return mvc.perform(op(patch(BASE + path)).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
	}

	private JsonNode patchOk(String path, String body) throws Exception {
		MvcResult r = patchRaw(path, body);
		assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
		return json(r);
	}

	private List<String> actions() {
		return jdbc.queryForList("SELECT action FROM audit_logs WHERE tenant_id = ? ORDER BY created_at, id", String.class, company.tenantId());
	}

	private String id() {
		return "/tenants/" + company.tenantId();
	}

	// ───────────── modelos ─────────────

	@Test
	void templatesListTheThreeBusinessTypesWithDefaults() throws Exception {
		JsonNode items = getOk("/templates").get("items");
		List<String> types = new ArrayList<>();
		items.forEach(t -> types.add(t.get("businessType").asString()));
		assertThat(types).contains("CLINIC", "SALON", "PSYCHOLOGIST");
		JsonNode clinic = null;
		for (JsonNode t : items) {
			if ("CLINIC".equals(t.get("businessType").asString())) {
				clinic = t;
			}
		}
		assertThat(clinic.get("label").asString()).isNotBlank();
		assertThat(clinic.get("services").size()).isPositive();
		assertThat(clinic.get("modules").toString()).contains("scheduling");
		assertThat(clinic.get("messages").get("welcome").asString()).isNotBlank();
		assertThat(clinic.get("businessHours").has("mon")).isTrue();
	}

	// ───────────── lista ─────────────

	@Test
	void listsCompaniesWithMetricsAndHidesArchivedByDefault() throws Exception {
		Psychologist archived = fx.company(Tenant.BusinessType.SALON, false);
		jdbc.update("UPDATE tenants SET status = 'ARCHIVED' WHERE id = ?", archived.tenantId());

		JsonNode items = getOk("/tenants?search=" + company.slug()).get("items");
		assertThat(items.size()).isEqualTo(1);
		JsonNode item = items.get(0);
		assertThat(item.get("id").asString()).isEqualTo(company.tenantId().toString());
		assertThat(item.get("businessType").asString()).isEqualTo("CLINIC");
		assertThat(item.get("status").asString()).isEqualTo("ACTIVE");
		assertThat(item.get("conversations30d").asInt()).isZero();
		assertThat(item.get("lastActivityAt").isNull()).isTrue();
		assertThat(item.get("activeChannels").toString()).contains("SIMULATOR");

		assertThat(getOk("/tenants?search=" + archived.slug()).get("items")).isEmpty();
		assertThat(getOk("/tenants?search=" + archived.slug() + "&status=ALL").get("items").size()).isEqualTo(1);
		assertThat(getOk("/tenants?search=" + archived.slug() + "&status=ARCHIVED").get("items").size()).isEqualTo(1);
		assertThat(getOk("/tenants?search=" + company.slug() + "&status=SUSPENDED").get("items")).isEmpty();
		mvc.perform(op(get(BASE + "/tenants?status=qualquer"))).andExpect(status().isBadRequest());
	}

	@Test
	void searchIsLiteralAndMatchesNameOrSlug() throws Exception {
		assertThat(getOk("/tenants?search=" + company.name().toUpperCase()).get("items").size()).isEqualTo(1);
		assertThat(getOk("/tenants?search=%25").get("items")).isEmpty();
	}

	// ───────────── detalhe ─────────────

	@Test
	void detailShowsCountsChannelsSimulatorAndMetrics() throws Exception {
		JsonNode d = getOk(id());
		assertThat(d.get("slug").asString()).isEqualTo(company.slug());
		assertThat(d.get("timezone").asString()).isEqualTo("America/Sao_Paulo");
		assertThat(d.get("simulator").get("enabled").asBoolean()).isTrue();
		assertThat(d.get("simulator").get("accessCodeRequired").asBoolean()).isFalse();
		assertThat(d.get("simulator").get("path").asString()).isEqualTo("/simulator/" + company.slug());
		assertThat(d.get("counts").get("members").asInt()).isEqualTo(1);
		assertThat(d.get("counts").get("services").asInt()).isPositive();
		assertThat(d.get("channels").get(0).get("channelType").asString()).isEqualTo("SIMULATOR");
		assertThat(d.get("channels").get(0).get("displayPhone").isNull()).isTrue();
		assertThat(d.has("metrics")).isTrue();
		mvc.perform(op(get(BASE + "/tenants/" + UUID.randomUUID()))).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.message").value("Empresa não encontrado"));
	}

	// ───────────── edição ─────────────

	@Test
	void updatesNameAndTimezoneAndAuditsTheChanges() throws Exception {
		JsonNode d = patchOk(id(), "{\"name\":\"Novo Nome\",\"timezone\":\"America/Manaus\"}");
		assertThat(d.get("name").asString()).isEqualTo("Novo Nome");
		assertThat(d.get("timezone").asString()).isEqualTo("America/Manaus");
		assertThat(actions()).contains("tenant.updated");
		assertThat(jdbc.queryForObject("SELECT metadata->'changes'->'name'->>'to' FROM audit_logs WHERE tenant_id = ? AND action = 'tenant.updated'",
				String.class, company.tenantId())).isEqualTo("Novo Nome");
	}

	@Test
	void anUpdateThatChangesNothingDoesNotAudit() throws Exception {
		patchOk(id(), "{\"name\":\"" + company.name() + "\"}");
		assertThat(actions()).doesNotContain("tenant.updated");
	}

	@Test
	void anEmptyUpdateOrOnlyAReasonIsRefused() throws Exception {
		assertThat(patchRaw(id(), "{}").getResponse().getStatus()).isEqualTo(400);
		assertThat(patchRaw(id(), "{\"reason\":\"sem mudança\"}").getResponse().getStatus()).isEqualTo(400);
		assertThat(patchRaw(id() + "/modules/faq", "{}").getResponse().getStatus()).isEqualTo(400);
	}

	@Test
	void changingTheSlugMovesTheSimulatorChannelAndRefusesTakenOrReservedSlugs() throws Exception {
		String newSlug = "novo-" + UUID.randomUUID().toString().substring(0, 8);
		patchOk(id(), "{\"slug\":\"" + newSlug + "\"}");
		assertThat(jdbc.queryForObject("SELECT external_id FROM channel_accounts WHERE tenant_id = ? AND channel_type = 'SIMULATOR'", String.class,
				company.tenantId())).isEqualTo(newSlug);
		mvc.perform(get("/api/v1/simulator/" + newSlug)).andExpect(status().isOk());
		mvc.perform(get("/api/v1/simulator/" + company.slug())).andExpect(status().isNotFound());

		Psychologist other = fx.company(Tenant.BusinessType.SALON, false);
		MvcResult taken = patchRaw(id(), "{\"slug\":\"" + other.slug() + "\"}");
		assertThat(taken.getResponse().getStatus()).isEqualTo(409);
		assertThat(json(taken).get("error").get("details").get(0).get("path").asString()).isEqualTo("slug");
		assertThat(patchRaw(id(), "{\"slug\":\"admin\"}").getResponse().getStatus()).isEqualTo(400);
		assertThat(patchRaw(id(), "{\"slug\":\"Ab\"}").getResponse().getStatus()).isEqualTo(400);
	}

	@Test
	void statusChangesAreAuditedWithTheReasonAndSuspendedCompaniesLoseTheSimulator() throws Exception {
		patchOk(id(), "{\"status\":\"SUSPENDED\",\"reason\":\"Inadimplência\"}");
		assertThat(actions()).contains("tenant.suspended");
		assertThat(jdbc.queryForObject("SELECT metadata->>'reason' FROM audit_logs WHERE tenant_id = ? AND action = 'tenant.suspended'", String.class,
				company.tenantId())).isEqualTo("Inadimplência");
		mvc.perform(get("/api/v1/simulator/" + company.slug())).andExpect(status().isNotFound());

		patchOk(id(), "{\"status\":\"ACTIVE\"}");
		patchOk(id(), "{\"status\":\"ARCHIVED\"}");
		assertThat(actions()).contains("tenant.reactivated", "tenant.archived");
		assertThat(patchRaw(id(), "{\"status\":\"PAUSADA\"}").getResponse().getStatus()).isEqualTo(400);
		assertThat(patchRaw(id(), "{\"nome\":\"x\"}").getResponse().getStatus()).isEqualTo(400);
	}

	// ───────────── canais ─────────────

	@Test
	void channelsShowTheSimulatorAndCanBeTurnedOffAndOn() throws Exception {
		JsonNode c = getOk(id() + "/channels");
		assertThat(c.get("simulator").get("enabled").asBoolean()).isTrue();
		assertThat(c.get("whatsappSignupAvailable").asBoolean()).isFalse();
		String channelId = c.get("accounts").get(0).get("id").asString();

		JsonNode off = patchOk(id() + "/channels/" + channelId, "{\"active\":false}");
		assertThat(off.get("accounts").get(0).get("active").asBoolean()).isFalse();
		mvc.perform(get("/api/v1/simulator/" + company.slug())).andExpect(status().isNotFound());
		patchOk(id() + "/channels/" + channelId, "{\"active\":false}");
		patchOk(id() + "/channels/" + channelId, "{\"active\":true}");
		assertThat(actions().stream().filter("channel.updated"::equals).count()).isEqualTo(2);
		mvc.perform(get("/api/v1/simulator/" + company.slug())).andExpect(status().isOk());

		mvc.perform(op(patch(BASE + id() + "/channels/" + UUID.randomUUID())).contentType(MediaType.APPLICATION_JSON).content("{\"active\":true}"))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.error.message").value("Canal não encontrado"));
		assertThat(patchRaw(id() + "/channels/" + channelId, "{}").getResponse().getStatus()).isEqualTo(400);
	}

	@Test
	void aChannelOfAnotherCompanyIsNotFoundThroughThisOne() throws Exception {
		Psychologist other = fx.company(Tenant.BusinessType.SALON, false);
		UUID otherChannel = jdbc.queryForObject("SELECT id FROM channel_accounts WHERE tenant_id = ?", UUID.class, other.tenantId());
		assertThat(patchRaw(id() + "/channels/" + otherChannel, "{\"active\":false}").getResponse().getStatus()).isEqualTo(404);
		assertThat(jdbc.queryForObject("SELECT active FROM channel_accounts WHERE id = ?", Boolean.class, otherChannel)).isTrue();
	}

	// ───────────── módulos ─────────────

	@Test
	void modulesListBothKnownModulesAndAcceptChanges() throws Exception {
		JsonNode items = getOk(id() + "/modules").get("items");
		assertThat(items.size()).isEqualTo(2);
		JsonNode scheduling = null;
		for (JsonNode m : items) {
			if ("scheduling".equals(m.get("key").asString())) {
				scheduling = m;
			}
		}
		assertThat(scheduling.get("label").asString()).isEqualTo("Agendamento");
		assertThat(scheduling.get("description").asString()).contains("Agendamento");
		assertThat(scheduling.get("configured").asBoolean()).isTrue();

		JsonNode after = patchOk(id() + "/modules/faq", "{\"enabled\":false,\"sortOrder\":5,\"config\":{\"k\":1}}");
		JsonNode faq = null;
		for (JsonNode m : after.get("items")) {
			if ("faq".equals(m.get("key").asString())) {
				faq = m;
			}
		}
		assertThat(faq.get("enabled").asBoolean()).isFalse();
		assertThat(faq.get("sortOrder").asInt()).isEqualTo(5);
		assertThat(faq.get("config").get("k").asInt()).isEqualTo(1);
		assertThat(after.get("items").get(1).get("key").asString()).isEqualTo("faq");
		assertThat(actions()).contains("module.updated");

		assertThat(patchRaw(id() + "/modules/nao-existe", "{\"enabled\":true}").getResponse().getStatus()).isEqualTo(404);
		assertThat(patchRaw(id() + "/modules/faq", "{\"enabled\":\"sim\"}").getResponse().getStatus()).isEqualTo(400);
	}

	@Test
	void anUnconfiguredModuleIsCreatedOnTheFirstChange() throws Exception {
		jdbc.update("DELETE FROM tenant_modules WHERE tenant_id = ? AND module_key = 'faq'", company.tenantId());
		JsonNode before = getOk(id() + "/modules").get("items");
		JsonNode faq = null;
		for (JsonNode m : before) {
			if ("faq".equals(m.get("key").asString())) {
				faq = m;
			}
		}
		assertThat(faq.get("configured").asBoolean()).isFalse();
		assertThat(faq.get("enabled").asBoolean()).isFalse();
		patchOk(id() + "/modules/faq", "{\"enabled\":true}");
		assertThat(jdbc.queryForObject("SELECT enabled FROM tenant_modules WHERE tenant_id = ? AND module_key = 'faq'", Boolean.class,
				company.tenantId())).isTrue();
	}
}
