package com.rhrosa.automation.partners;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.rhrosa.automation.auth.TokenService;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.mail.MailMessage;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.support.RecordingMailer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pedidos de parceria vindos da landing page: a rota é pública (chamada pelo servidor da landing), valida
 * tudo, não repete pedido do mesmo e-mail, avisa o operador por e-mail e só o console lê a lista.
 */
@TestPropertySource(properties = { "partners.notify-email=parcerias@visaopsi.test",
		"partners.api-key=" + PartnerApplicationsIT.KEY })
class PartnerApplicationsIT extends PostgresIT {

	static final String KEY = "chave-da-landing-com-bastante-entropia-0123456789";

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String PUBLIC = "/api/v1/public/partner-applications";
	private static final String PLATFORM = "/api/v1/platform/partner-applications";
	private static final String NOTIFY = "parcerias@visaopsi.test";

	@Autowired
	MockMvc mvc;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	AuthFixtures auth;
	@Autowired
	TokenService tokens;
	@Autowired
	RecordingMailer mailer;

	String operator;

	@BeforeEach
	void setUp() {
		mailer.reset();
		User op = auth.user();
		auth.makePlatformAdmin(op);
		operator = "Bearer " + tokens.sign(op.getId(), null).token();
	}

	private static String email() {
		return "parceira." + System.nanoTime() + "@exemplo.com";
	}

	/** O que o servidor da landing envia (lib/parceria.ts, paraPayload). */
	private static String body(String email) {
		return """
				{"name":"Ana Souza","email":"%s","phone":"11999990001","crp":"06/123456","experience":"2-a-5",
				"format":"online","challenge":"Controlar os pagamentos","source":"landing"}""".formatted(email);
	}

	/** O servidor da landing manda a chave combinada no cabeçalho. */
	private MvcResult submit(String json) throws Exception {
		return mvc.perform(post(PUBLIC).header("X-Partner-Key", KEY).contentType(MediaType.APPLICATION_JSON)
				.content(json)).andReturn();
	}

	private int rows(String email) {
		return jdbc.queryForObject("SELECT count(*) FROM partner_applications WHERE email = ?", Integer.class, email);
	}

	private void awaitMailToOperator(int count) {
		await().atMost(Duration.ofSeconds(5)).until(() -> mailer.sentTo(NOTIFY).size() >= count);
	}

	@Test
	void aValidApplicationIsStoredAndTheOperatorIsEmailed() throws Exception {
		String email = email();
		MvcResult r = submit(body(email));
		assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
		assertThat(JSON.readTree(r.getResponse().getContentAsString()).path("ok").asBoolean()).isTrue();

		assertThat(jdbc.queryForMap("SELECT name, phone, crp, experience, format, challenge, source, status "
				+ "FROM partner_applications WHERE email = ?", email))
				.containsEntry("name", "Ana Souza").containsEntry("phone", "11999990001")
				.containsEntry("crp", "06/123456").containsEntry("experience", "2-a-5")
				.containsEntry("format", "online").containsEntry("challenge", "Controlar os pagamentos")
				.containsEntry("source", "landing").containsEntry("status", "NEW");

		awaitMailToOperator(1);
		MailMessage mail = mailer.sentTo(NOTIFY).getFirst();
		assertThat(mail.subject()).isEqualTo("Novo pedido de parceria: Ana Souza");
		assertThat(mail.text()).contains(email).contains("(11) 99999-0001").contains("06/123456")
				.contains("De 2 a 5 anos").contains("Online").contains("Controlar os pagamentos")
				.contains("/platform/parceiros");
		assertThat(mailer.sentTo(email)).as("a candidata não recebe e-mail desta rota").isEmpty();
	}

	@Test
	void aRequestWithoutTheLandingKeyIsRefusedAndNothingIsStored() throws Exception {
		String email = email();
		var result = mvc.perform(post(PUBLIC).contentType(MediaType.APPLICATION_JSON).content(body(email)))
				.andReturn();
		assertThat(result.getResponse().getStatus()).isEqualTo(401);
		assertThat(rows(email)).isZero();
		assertThat(mailer.sentTo(NOTIFY)).isEmpty();
	}

	@Test
	void aWrongKeyIsRefusedAndNothingIsStored() throws Exception {
		String email = email();
		var result = mvc.perform(post(PUBLIC).header("X-Partner-Key", KEY + "x")
				.contentType(MediaType.APPLICATION_JSON).content(body(email))).andReturn();
		assertThat(result.getResponse().getStatus()).isEqualTo(401);
		assertThat(rows(email)).isZero();
	}

	@Test
	void theKeyIsCheckedBeforeTheDataSoAnInvalidBodyWithoutKeyIsStill401() throws Exception {
		var result = mvc.perform(post(PUBLIC).contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn();
		assertThat(result.getResponse().getStatus()).isEqualTo(401);
	}

	@Test
	void theSameEmailIsNotStoredOrAnnouncedTwice() throws Exception {
		String email = email();
		assertThat(submit(body(email)).getResponse().getStatus()).isEqualTo(201);
		awaitMailToOperator(1);
		MvcResult again = submit(body(email.toUpperCase()));
		assertThat(again.getResponse().getStatus()).as("não revela que já existia").isEqualTo(201);
		assertThat(rows(email)).isEqualTo(1);
		Thread.sleep(300);
		assertThat(mailer.sentTo(NOTIFY)).hasSize(1);
	}

	@Test
	void theDecoyFieldDiscardsTheRequestQuietly() throws Exception {
		String email = email();
		String json = body(email).replace("\"source\"", "\"website\":\"http://spam.example\",\"source\"");
		assertThat(submit(json).getResponse().getStatus()).isEqualTo(201);
		assertThat(rows(email)).isZero();
		Thread.sleep(300);
		assertThat(mailer.sentTo(NOTIFY)).isEmpty();
	}

	@Test
	void invalidDataIsRefusedWithTheFieldName() throws Exception {
		String ok = body(email());
		record Case(String json, String field) {
		}
		for (Case c : List.of(new Case(ok.replace("Ana Souza", "A"), "name"),
				new Case(ok.replaceAll("\"email\":\"[^\"]*\"", "\"email\":\"sem-arroba\""), "email"),
				new Case(ok.replace("11999990001", "123"), "phone"), new Case(ok.replace("06/123456", "123456"), "crp"),
				new Case(ok.replace("2-a-5", "dez-anos"), "experience"),
				new Case(ok.replace("\"online\"", "\"hibrido\""), "format"),
				new Case(ok.replace("Controlar os pagamentos", "x".repeat(1001)), "challenge"))) {
			MvcResult r = submit(c.json());
			assertThat(r.getResponse().getStatus()).as(c.field() + ": " + r.getResponse().getContentAsString())
					.isEqualTo(400);
			assertThat(r.getResponse().getContentAsString()).contains("\"path\":\"" + c.field() + "\"");
		}
	}

	@Test
	void theChallengeIsOptional() throws Exception {
		String email = email();
		String json = body(email).replace("\"challenge\":\"Controlar os pagamentos\",", "");
		assertThat(submit(json).getResponse().getStatus()).isEqualTo(201);
		assertThat(jdbc.queryForObject("SELECT challenge FROM partner_applications WHERE email = ?", String.class,
				email)).isNull();
	}

	@Test
	void theSameEmailCannotFloodTheEndpoint() throws Exception {
		String email = email();
		for (int i = 0; i < 3; i++) {
			assertThat(submit(body(email)).getResponse().getStatus()).isEqualTo(201);
		}
		assertThat(submit(body(email)).getResponse().getStatus()).isEqualTo(429);
	}

	@Test
	void onlyTheOperatorReadsTheList() throws Exception {
		mvc.perform(get(PLATFORM)).andExpect(status().isUnauthorized());
		var company = auth.sessionWithSettings();
		mvc.perform(get(PLATFORM).header("Authorization", "Bearer " + company.token())).andExpect(status().isForbidden());
	}

	@Test
	void theOperatorListsFiltersAndChangesTheStatus() throws Exception {
		String email = email();
		submit(body(email));
		JsonNode all = JSON.readTree(mvc.perform(get(PLATFORM).header("Authorization", operator)).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString());
		JsonNode item = null;
		for (JsonNode n : all.path("items")) {
			if (n.path("email").asString().equals(email)) {
				item = n;
			}
		}
		assertThat(item).as("o pedido aparece na lista").isNotNull();
		assertThat(item.path("status").asString()).isEqualTo("NEW");
		assertThat(item.path("phone").asString()).isEqualTo("11999990001");
		assertThat(all.path("counts").path("NEW").asInt()).isGreaterThanOrEqualTo(1);
		String id = item.path("id").asString();

		MvcResult changed = mvc.perform(patch(PLATFORM + "/" + id).header("Authorization", operator)
				.contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CONTACTED\"}")).andReturn();
		assertThat(changed.getResponse().getStatus()).as(changed.getResponse().getContentAsString()).isEqualTo(200);
		assertThat(JSON.readTree(changed.getResponse().getContentAsString()).path("status").asString())
				.isEqualTo("CONTACTED");

		JsonNode contacted = JSON.readTree(mvc.perform(get(PLATFORM + "?status=CONTACTED").header("Authorization", operator))
				.andReturn().getResponse().getContentAsString());
		assertThat(contacted.path("items").findValuesAsString("email")).contains(email);
		JsonNode news = JSON.readTree(mvc.perform(get(PLATFORM + "?status=NEW").header("Authorization", operator))
				.andReturn().getResponse().getContentAsString());
		assertThat(news.path("items").findValuesAsString("email")).doesNotContain(email);

		assertThat(jdbc.queryForObject("SELECT metadata->>'from' || '>' || (metadata->>'to') FROM audit_logs "
				+ "WHERE action = 'partner_application.status_changed' AND metadata->>'applicationId' = ?", String.class,
				id)).isEqualTo("NEW>CONTACTED");
		assertThat(jdbc.queryForObject("SELECT metadata::text FROM audit_logs WHERE action = "
				+ "'partner_application.status_changed' AND metadata->>'applicationId' = ?", String.class, id))
				.as("a auditoria não guarda dados pessoais").doesNotContain(email).doesNotContain("Ana");
	}

	@Test
	void anUnknownStatusOrIdIsRefused() throws Exception {
		String email = email();
		submit(body(email));
		String id = jdbc.queryForObject("SELECT id::text FROM partner_applications WHERE email = ?", String.class, email);
		mvc.perform(patch(PLATFORM + "/" + id).header("Authorization", operator).contentType(MediaType.APPLICATION_JSON)
				.content("{\"status\":\"QUALQUER\"}")).andExpect(status().isBadRequest());
		mvc.perform(patch(PLATFORM + "/" + UUID.randomUUID()).header("Authorization", operator)
				.contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"APPROVED\"}"))
				.andExpect(status().isNotFound());
		mvc.perform(get(PLATFORM + "?status=QUALQUER").header("Authorization", operator)).andExpect(status().isBadRequest());
	}
}
