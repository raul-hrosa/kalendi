package com.rhrosa.automation.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Cadastro de planos e complementos no console: só o operador, com validação estrita e auditoria. */
class PlatformCatalogIT extends PostgresIT {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String BASE = "/api/v1/platform/catalog";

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
	int seq;

	@BeforeEach
	void setUp() {
		User op = auth.user();
		auth.makePlatformAdmin(op);
		operator = "Bearer " + tokens.sign(op.getId(), null).token();
		seq = 0;
	}

	private MockHttpServletRequestBuilder op(MockHttpServletRequestBuilder req) {
		return req.header("Authorization", operator).header("Origin", "http://localhost:3000");
	}

	private MvcResult send(MockHttpServletRequestBuilder req, String body) throws Exception {
		return mvc.perform(op(req).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
	}

	private JsonNode ok(MvcResult r, int expected) throws Exception {
		assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(expected);
		return JSON.readTree(r.getResponse().getContentAsString());
	}

	private String key(String prefix) {
		return prefix + (++seq) + Long.toString(System.nanoTime() % 100000, 36).toUpperCase();
	}

	private String firstError(MvcResult r) throws Exception {
		assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(400);
		return JSON.readTree(r.getResponse().getContentAsString()).path("error").path("details").path(0).path("path")
				.asString();
	}

	private String addon(String key) throws Exception {
		ok(send(post(BASE + "/addons"), "{\"key\":\"" + key + "\",\"name\":\"Videochamada\",\"monthlyPriceCents\":990,"
				+ "\"features\":[{\"key\":\"VIDEO_ROOM\"}]}"), 201);
		return key;
	}

	@Test
	void theCatalogListsTheSeededPlansAndTheKnownFeatures() throws Exception {
		JsonNode c = ok(mvc.perform(op(get(BASE))).andReturn(), 200);
		assertThat(c.path("plans").path(0).path("key").asString()).isEqualTo("BASIC");
		assertThat(c.path("plans").path(0).path("monthlyPriceCents").asInt()).isEqualTo(1990);
		assertThat(c.path("plans").path(1).path("active").asBoolean()).isFalse();
		assertThat(c.path("features").findValuesAsString("key")).contains("WHATSAPP_MESSAGES", "VIDEO_ROOM");
		assertThat(c.path("features").path(0).path("kind").asString()).isIn("QUOTA", "FLAG");
	}

	@Test
	void anAddonAndAPlanThatAcceptsItAreCreatedAndReadBack() throws Exception {
		String addonKey = addon(key("VIDEO"));
		String planKey = key("PRO");
		JsonNode plan = ok(send(post(BASE + "/plans"), "{\"key\":\"" + planKey + "\",\"name\":\"Profissional\","
				+ "\"description\":\"Para quem atende muito\",\"monthlyPriceCents\":3990,\"sortOrder\":5,"
				+ "\"addonKeys\":[\"" + addonKey + "\"],\"features\":[{\"key\":\"WHATSAPP_MESSAGES\",\"quota\":150}]}"), 201);
		assertThat(plan.path("active").asBoolean()).isTrue();
		assertThat(plan.path("addonKeys").path(0).asString()).isEqualTo(addonKey);

		JsonNode listed = ok(mvc.perform(op(get(BASE))).andReturn(), 200);
		JsonNode mine = null;
		for (JsonNode p : listed.path("plans")) {
			if (planKey.equals(p.path("key").asString())) {
				mine = p;
			}
		}
		assertThat(mine).isNotNull();
		assertThat(mine.path("features").path(0).path("quota").asInt()).isEqualTo(150);
		assertThat(mine.path("monthlyPriceCents").asInt()).isEqualTo(3990);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'catalog.plan_created' "
				+ "AND metadata->>'key' = ?", Integer.class, planKey)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'catalog.addon_created' "
				+ "AND metadata->>'key' = ?", Integer.class, addonKey)).isEqualTo(1);
	}

	@Test
	void aRepeatedKeyIs409() throws Exception {
		String k = key("DUP");
		ok(send(post(BASE + "/plans"), "{\"key\":\"" + k + "\",\"name\":\"A\",\"monthlyPriceCents\":100}"), 201);
		assertThat(send(post(BASE + "/plans"), "{\"key\":\"" + k + "\",\"name\":\"B\",\"monthlyPriceCents\":200}")
				.getResponse().getStatus()).isEqualTo(409);
		assertThat(send(post(BASE + "/plans"), "{\"key\":\"BASIC\",\"name\":\"B\",\"monthlyPriceCents\":200}")
				.getResponse().getStatus()).isEqualTo(409);
	}

	@Test
	void invalidInputIs400AtTheOffendingField() throws Exception {
		String k = key("VAL");
		assertThat(firstError(send(post(BASE + "/plans"), "{\"key\":\"minusculo\",\"name\":\"A\",\"monthlyPriceCents\":1}")))
				.isEqualTo("key");
		assertThat(firstError(send(post(BASE + "/plans"), "{\"key\":\"" + k + "\",\"name\":\"\",\"monthlyPriceCents\":1}")))
				.isEqualTo("name");
		assertThat(firstError(send(post(BASE + "/plans"), "{\"key\":\"" + k + "\",\"name\":\"A\",\"monthlyPriceCents\":-1}")))
				.isEqualTo("monthlyPriceCents");
		assertThat(firstError(send(post(BASE + "/plans"), "{\"key\":\"" + k + "\",\"name\":\"A\",\"monthlyPriceCents\":1000001}")))
				.isEqualTo("monthlyPriceCents");
		assertThat(firstError(send(post(BASE + "/plans"),
				"{\"key\":\"" + k + "\",\"name\":\"A\",\"monthlyPriceCents\":1,\"extra\":1}"))).isEqualTo("extra");
		assertThat(firstError(send(post(BASE + "/plans"), "{\"key\":\"" + k + "\",\"name\":\"A\",\"monthlyPriceCents\":1,"
				+ "\"features\":[{\"key\":\"INVENTADO\"}]}"))).isEqualTo("features[0].key");
		assertThat(firstError(send(post(BASE + "/plans"), "{\"key\":\"" + k + "\",\"name\":\"A\",\"monthlyPriceCents\":1,"
				+ "\"features\":[{\"key\":\"VIDEO_ROOM\",\"quota\":3}]}"))).isEqualTo("features[0].quota");
		assertThat(firstError(send(post(BASE + "/plans"), "{\"key\":\"" + k + "\",\"name\":\"A\",\"monthlyPriceCents\":1,"
				+ "\"features\":[{\"key\":\"WHATSAPP_MESSAGES\"}]}"))).isEqualTo("features[0].quota");
		assertThat(firstError(send(post(BASE + "/plans"), "{\"key\":\"" + k + "\",\"name\":\"A\",\"monthlyPriceCents\":1,"
				+ "\"addonKeys\":[\"NAO_EXISTE\"]}"))).isEqualTo("addonKeys[0]");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM plans WHERE key = ?", Integer.class, k)).isZero();
	}

	@Test
	void editingAPlanChangesItsFieldsAndReplacesTheListsItReceives() throws Exception {
		String addonKey = addon(key("VIDEO"));
		String planKey = key("ED");
		ok(send(post(BASE + "/plans"), "{\"key\":\"" + planKey + "\",\"name\":\"Antigo\",\"monthlyPriceCents\":2000,"
				+ "\"features\":[{\"key\":\"WHATSAPP_MESSAGES\",\"quota\":10}]}"), 201);
		JsonNode edited = ok(send(patch(BASE + "/plans/" + planKey), "{\"name\":\"Novo\",\"monthlyPriceCents\":2500,"
				+ "\"active\":false,\"addonKeys\":[\"" + addonKey + "\"]}"), 200);
		assertThat(edited.path("name").asString()).isEqualTo("Novo");
		assertThat(edited.path("monthlyPriceCents").asInt()).isEqualTo(2500);
		assertThat(edited.path("active").asBoolean()).isFalse();
		assertThat(edited.path("addonKeys").path(0).asString()).isEqualTo(addonKey);
		// Lista não enviada fica como estava.
		assertThat(edited.path("features").path(0).path("quota").asInt()).isEqualTo(10);

		JsonNode cleared = ok(send(patch(BASE + "/plans/" + planKey), "{\"addonKeys\":[],\"features\":[]}"), 200);
		assertThat(cleared.path("addonKeys")).isEmpty();
		assertThat(cleared.path("features")).isEmpty();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'catalog.plan_updated' "
				+ "AND metadata->>'key' = ?", Integer.class, planKey)).isEqualTo(2);
	}

	@Test
	void editingAnAddonWorksAndPatchErrorsAreClear() throws Exception {
		String addonKey = addon(key("VIDEO"));
		JsonNode edited = ok(send(patch(BASE + "/addons/" + addonKey), "{\"monthlyPriceCents\":1490,\"active\":false}"), 200);
		assertThat(edited.path("monthlyPriceCents").asInt()).isEqualTo(1490);
		assertThat(edited.path("active").asBoolean()).isFalse();
		assertThat(send(patch(BASE + "/addons/" + addonKey), "{}").getResponse().getStatus()).isEqualTo(400);
		assertThat(send(patch(BASE + "/addons/NAO_EXISTE"), "{\"name\":\"X\"}").getResponse().getStatus()).isEqualTo(404);
		assertThat(send(patch(BASE + "/plans/NAO_EXISTE"), "{\"name\":\"X\"}").getResponse().getStatus()).isEqualTo(404);
		assertThat(firstError(send(patch(BASE + "/plans/BASIC"), "{\"monthlyPriceCents\":\"caro\"}")))
				.isEqualTo("monthlyPriceCents");
	}

	@Test
	void changingAPlanPriceDoesNotTouchWhoAlreadySubscribed() throws Exception {
		PublicFixtures.Psychologist company = fx.company(false);
		jdbc.update("INSERT INTO subscriptions (tenant_id, plan_key, status, trial_ends_at, updated_at) "
				+ "VALUES (?, 'BASIC', 'ACTIVE', now(), now())", company.tenantId());
		String k = key("PRC");
		ok(send(post(BASE + "/plans"), "{\"key\":\"" + k + "\",\"name\":\"X\",\"monthlyPriceCents\":100}"), 201);
		ok(send(patch(BASE + "/plans/BASIC"), "{\"monthlyPriceCents\":2990}"), 200);
		assertThat(jdbc.queryForObject("SELECT plan_key FROM subscriptions WHERE tenant_id = ?", String.class,
				company.tenantId())).isEqualTo("BASIC");
		ok(send(patch(BASE + "/plans/BASIC"), "{\"monthlyPriceCents\":1990}"), 200);
	}

	@Test
	void aCompanyAdminCannotReadOrChangeTheCatalog() throws Exception {
		PublicFixtures.Psychologist company = fx.company(false);
		String panel = "Bearer " + fx.panelToken(company.tenantId());
		mvc.perform(get(BASE).header("Authorization", panel).header("Origin", "http://localhost:3000"))
				.andExpect(status().isForbidden());
		mvc.perform(post(BASE + "/plans").header("Authorization", panel).header("Origin", "http://localhost:3000")
				.contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"HACK\",\"name\":\"A\",\"monthlyPriceCents\":1}"))
				.andExpect(status().isForbidden());
	}
}
