package com.rhrosa.automation.appointments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.rhrosa.automation.engine.Zones;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.support.PostgresIT;

/**
 * O valor da sessão: o da sessão vale mais que o do paciente, que vale mais que o do serviço. Realizada a sessão, o
 * valor fica gravado nela. Cada mudança de valor e de pagamento deixa rastro na auditoria.
 */
class SessionPriceIT extends PostgresIT {

	private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	JdbcTemplate jdbc;

	private static LocalDate monday() {
		LocalDate d = LocalDate.now(ZONE).plusDays(3);
		while (d.getDayOfWeek() != DayOfWeek.MONDAY) {
			d = d.plusDays(1);
		}
		return d;
	}

	private static String at(String hhmm) {
		return Zones.toInstant(monday(), LocalTime.parse(hhmm), ZONE).toString();
	}

	private record Setup(Session s, String serviceId) {
	}

	private Setup setup() throws Exception {
		Session s = fx.sessionWithSettings();
		String body = mvc.perform(post("/api/v1/services").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Sessão\",\"durationMinutes\":50,\"price\":180}")).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		return new Setup(s, JsonPath.read(body, "$.id"));
	}

	private String patient(Setup u, String sessionPriceJson) throws Exception {
		String phone = "+55119" + (long) (Math.random() * 90_000_000L + 10_000_000L);
		String body = mvc.perform(post("/api/v1/contacts").header("Authorization", u.s().bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Ana Paula\",\"phone\":\"" + phone + "\""
						+ (sessionPriceJson == null ? "" : ",\"sessionPrice\":" + sessionPriceJson) + "}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	private String session(Setup u, String contactId, String hhmm) throws Exception {
		String body = mvc.perform(post("/api/v1/appointments").header("Authorization", u.s().bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"serviceId\":\"" + u.serviceId()
						+ "\",\"startsAt\":\"" + at(hhmm) + "\",\"contactId\":\"" + contactId + "\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	private ResultActions patchSession(Setup u, String id, String json) throws Exception {
		return mvc.perform(patch("/api/v1/appointments/" + id).header("Authorization", u.s().bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private ResultActions patchPatient(Setup u, String id, String json) throws Exception {
		return mvc.perform(patch("/api/v1/contacts/" + id).header("Authorization", u.s().bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private ResultActions patchService(Setup u, String json) throws Exception {
		return mvc.perform(patch("/api/v1/services/" + u.serviceId()).header("Authorization", u.s().bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private List<String> audit(Setup u, String action) {
		return jdbc.queryForList("SELECT metadata::text FROM audit_logs WHERE action = ? AND tenant_id = ? "
				+ "ORDER BY created_at", String.class, action, u.s().tenant().getId());
	}

	// ---- prioridade ----

	@Test
	void theSessionPriceBeatsThePatientPriceWhichBeatsTheServicePrice() throws Exception {
		Setup u = setup();
		String ana = patient(u, null);
		String id = session(u, ana, "09:00");

		// só o serviço tem valor
		patchSession(u, id, "{\"notes\":\"x\"}").andExpect(jsonPath("$.price").value(180.0))
				.andExpect(jsonPath("$.priceSource").value("SERVICE"));

		// o paciente combinou outro valor
		patchPatient(u, ana, "{\"sessionPrice\":120}").andExpect(status().isOk())
				.andExpect(jsonPath("$.sessionPrice").value(120.0));
		patchSession(u, id, "{\"notes\":\"y\"}").andExpect(jsonPath("$.price").value(120.0))
				.andExpect(jsonPath("$.priceSource").value("PATIENT"));

		// esta sessão em particular
		patchSession(u, id, "{\"price\":90.5}").andExpect(status().isOk()).andExpect(jsonPath("$.price").value(90.5))
				.andExpect(jsonPath("$.priceSource").value("SESSION"));

		// apagar o valor da sessão volta ao do paciente; apagar o do paciente volta ao do serviço
		patchSession(u, id, "{\"price\":null}").andExpect(jsonPath("$.price").value(120.0))
				.andExpect(jsonPath("$.priceSource").value("PATIENT"));
		patchPatient(u, ana, "{\"sessionPrice\":null}").andExpect(jsonPath("$.sessionPrice").isEmpty());
		patchSession(u, id, "{\"notes\":\"z\"}").andExpect(jsonPath("$.price").value(180.0))
				.andExpect(jsonPath("$.priceSource").value("SERVICE"));
	}

	@Test
	void theListOfPatientsCarriesThePatientPriceSoEditingDoesNotWipeIt() throws Exception {
		Setup u = setup();
		patient(u, "135.5");
		mvc.perform(get("/api/v1/contacts").header("Authorization", u.s().bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].sessionPrice").value(135.5));
	}

	@Test
	void aPatientCanBeCreatedWithItsOwnPrice() throws Exception {
		Setup u = setup();
		String id = patient(u, "150.25");
		mvc.perform(get("/api/v1/contacts/" + id).header("Authorization", u.s().bearer()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.sessionPrice").value(150.25));
	}

	@Test
	void invalidPricesAreRefused() throws Exception {
		Setup u = setup();
		String ana = patient(u, null);
		String id = session(u, ana, "09:00");
		for (String bad : new String[] { "-1", "\"abc\"", "100000000", "true" }) {
			patchPatient(u, ana, "{\"sessionPrice\":" + bad + "}").andExpect(status().isBadRequest());
			patchSession(u, id, "{\"price\":" + bad + "}").andExpect(status().isBadRequest());
		}
		// zero vale: sessão sem cobrança
		patchSession(u, id, "{\"price\":0}").andExpect(status().isOk()).andExpect(jsonPath("$.price").value(0.0));
	}

	// ---- congelar ao realizar ----

	@Test
	void completingASessionKeepsItsPriceEvenIfThePricesChangeLater() throws Exception {
		Setup u = setup();
		String ana = patient(u, "120");
		String done = session(u, ana, "09:00");
		String open = session(u, ana, "10:00");
		patchSession(u, done, "{\"status\":\"COMPLETED\"}").andExpect(status().isOk());

		patchPatient(u, ana, "{\"sessionPrice\":150}").andExpect(status().isOk());
		patchService(u, "{\"price\":200}").andExpect(status().isOk());

		// a realizada continua em 120; a que ainda não aconteceu acompanha os valores novos
		patchSession(u, done, "{\"notes\":\"a\"}").andExpect(jsonPath("$.price").value(120.0))
				.andExpect(jsonPath("$.priceSource").value("SESSION"));
		patchSession(u, open, "{\"notes\":\"b\"}").andExpect(jsonPath("$.price").value(150.0))
				.andExpect(jsonPath("$.priceSource").value("PATIENT"));
	}

	@Test
	void whatIsLeftToReceiveUsesTheEffectivePrice() throws Exception {
		Setup u = setup();
		String ana = patient(u, "120");
		String id = session(u, ana, "09:00");
		String id2 = session(u, ana, "10:00");
		patchSession(u, id, "{\"status\":\"COMPLETED\"}").andExpect(status().isOk());
		patchSession(u, id2, "{\"status\":\"COMPLETED\",\"price\":80}").andExpect(status().isOk());

		mvc.perform(get("/api/v1/contacts").header("Authorization", u.s().bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].receivable.count").value(2))
				.andExpect(jsonPath("$.items[0].receivable.cents").value(20000));
	}

	// ---- rastro ----

	@Test
	void changingTheServicePriceIsAudited() throws Exception {
		Setup u = setup();
		patchService(u, "{\"price\":200}").andExpect(status().isOk());
		patchService(u, "{\"price\":200}").andExpect(status().isOk()); // sem mudança: sem rastro

		assertThat(audit(u, "service.price_changed")).hasSize(1);
		assertThat(audit(u, "service.price_changed").get(0)).contains("180").contains("200").contains(u.serviceId());
		assertThat(fx.auditCount("service.price_changed", u.s().user().getId())).isEqualTo(1);
	}

	@Test
	void changingTheServiceDurationIsAuditedApart() throws Exception {
		Setup u = setup();
		patchService(u, "{\"durationMinutes\":60}").andExpect(status().isOk());
		assertThat(audit(u, "service.duration_changed")).hasSize(1);
		assertThat(audit(u, "service.price_changed")).isEmpty();
	}

	@Test
	void changingThePatientPriceIsAudited() throws Exception {
		Setup u = setup();
		String ana = patient(u, null);
		patchPatient(u, ana, "{\"sessionPrice\":120}").andExpect(status().isOk());
		patchPatient(u, ana, "{\"sessionPrice\":120}").andExpect(status().isOk());
		patchPatient(u, ana, "{\"sessionPrice\":null}").andExpect(status().isOk());

		List<String> events = audit(u, "contact.price_changed");
		assertThat(events).hasSize(2);
		assertThat(events.get(0)).contains(ana).contains("120");
		// o histórico guarda o valor, e nunca o nome ou o telefone do paciente
		assertThat(events.get(0)).doesNotContain("Ana").doesNotContain("+55");
	}

	@Test
	void changingASessionPriceIsAudited() throws Exception {
		Setup u = setup();
		String id = session(u, patient(u, "120"), "09:00");
		patchSession(u, id, "{\"price\":90}").andExpect(status().isOk());
		patchSession(u, id, "{\"price\":90}").andExpect(status().isOk());

		List<String> events = audit(u, "appointment.price_changed");
		assertThat(events).hasSize(1);
		assertThat(events.get(0)).contains(id).contains("90");
	}

	@Test
	void payingAndUndoingAreAuditedWithTheValueAtTheTime() throws Exception {
		Setup u = setup();
		String id = session(u, patient(u, "120"), "09:00");
		patchSession(u, id, "{\"status\":\"COMPLETED\"}").andExpect(status().isOk());
		patchSession(u, id, "{\"paid\":true}").andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(true));
		patchSession(u, id, "{\"paid\":true}").andExpect(status().isOk()); // já estava pago: sem rastro
		patchSession(u, id, "{\"paid\":false}").andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(false));

		List<String> events = audit(u, "appointment.payment_changed");
		assertThat(events).hasSize(2);
		assertThat(events.get(0)).contains(id).contains("\"paid\": true").contains("120");
		assertThat(events.get(1)).contains("\"paid\": false");
	}

	@Test
	void anotherCompanyCannotTouchAPatientOrSessionPrice() throws Exception {
		Setup u = setup();
		Setup other = setup();
		String ana = patient(u, "120");
		String id = session(u, ana, "09:00");
		patchPatient(other, ana, "{\"sessionPrice\":1}").andExpect(status().isNotFound());
		patchSession(other, id, "{\"price\":1}").andExpect(status().isNotFound());
		assertThat(UUID.fromString(id)).isNotNull();
	}
}
