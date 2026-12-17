package com.rhrosa.automation.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.rhrosa.automation.channels.ChannelSecrets;
import com.rhrosa.automation.engine.Zones;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.support.GoogleApiStub;
import com.rhrosa.automation.support.PostgresIT;

/** O Meet automático nas sessões online (spec 7.6): cria, move e apaga o evento, e nunca derruba a ação do psicólogo. */
class MeetIT extends PostgresIT {

	private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
	private static final String PATIENT = "\"contact\":{\"name\":\"João Souza\",\"phone\":\"+5511999990001\"}";

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	JdbcTemplate jdbc;

	@BeforeEach
	void clean() {
		GoogleApiStub.reset();
	}

	// ───────────── apoio ─────────────

	private record Setup(Session session, String service) {
	}

	private static LocalDate monday(int weeksAhead) {
		LocalDate d = LocalDate.now(ZONE).plusDays(3).plusWeeks(weeksAhead);
		while (d.getDayOfWeek() != DayOfWeek.MONDAY) {
			d = d.plusDays(1);
		}
		return d;
	}

	private static String at(LocalDate day, String hhmm) {
		return Zones.toInstant(day, LocalTime.parse(hhmm), ZONE).toString();
	}

	private Setup setup(boolean connected) throws Exception {
		Session s = fx.sessionWithSettings();
		String body = mvc.perform(post("/api/v1/services").header("Authorization", s.bearer()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Consulta\",\"durationMinutes\":50}")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString();
		if (connected) {
			connect(s, "CONNECTED");
		}
		return new Setup(s, JsonPath.read(body, "$.id"));
	}

	private void connect(Session s, String status) {
		jdbc.update("DELETE FROM google_connections WHERE tenant_id = ?", s.tenant().getId());
		jdbc.update("INSERT INTO google_connections (id, tenant_id, google_email, refresh_token_sealed, status, updated_at) "
				+ "VALUES (gen_random_uuid(), ?, 'psi@gmail.com', ?, CAST(? AS \"GoogleConnectionStatus\"), now())", s.tenant().getId(),
				ChannelSecrets.encrypt("rt-" + s.tenant().getId(), CHANNEL_SECRETS_KEY), status);
	}

	private ResultActions book(Setup u, String startsAt, String modality) throws Exception {
		return mvc.perform(post("/api/v1/appointments").header("Authorization", u.session().bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"serviceId\":\"" + u.service() + "\",\"startsAt\":\"" + startsAt
						+ "\",\"modality\":\"" + modality + "\"," + PATIENT + "}"));
	}

	private String bookOnline(Setup u, String hhmm) throws Exception {
		String body = book(u, at(monday(0), hhmm), "ONLINE").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	private ResultActions patchAppt(Setup u, String id, String path, String json) throws Exception {
		return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/v1/appointments/" + id + path).header("Authorization", u.session().bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private ResultActions postTo(Setup u, String id, String path, String json) throws Exception {
		return mvc.perform(post("/api/v1/appointments/" + id + path).header("Authorization", u.session().bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private Map<String, Object> row(String id) {
		return jdbc.queryForMap("SELECT meet_url, google_event_id, status::text AS status FROM appointments WHERE id = ?", UUID.fromString(id));
	}

	private String pendingOnline(Setup u, String hhmm) {
		UUID contact = jdbc.queryForObject("INSERT INTO contacts (id, tenant_id, name, phone, created_at, updated_at) VALUES "
				+ "(gen_random_uuid(), ?, 'Maria', ?, now(), now()) RETURNING id", UUID.class, u.session().tenant().getId(),
				"+55119" + (long) (Math.random() * 90_000_000L + 10_000_000L));
		var start = OffsetDateTime.ofInstant(Zones.toInstant(monday(0), LocalTime.parse(hhmm), ZONE), ZoneOffset.UTC);
		return jdbc.queryForObject("INSERT INTO appointments (id, tenant_id, contact_id, service_id, source, scheduled_at, ends_at, status, "
				+ "modality, created_at, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, 'PUBLIC_LINK', ?, ?, 'PENDING', 'ONLINE', now(), now()) "
				+ "RETURNING id::text", String.class, u.session().tenant().getId(), contact, UUID.fromString(u.service()), start,
				start.plusMinutes(50));
	}

	// ───────────── criar ─────────────

	@Test
	void anOnlineSessionGetsAnEventAndTheMeetLink() throws Exception {
		Setup u = setup(true);
		String id = bookOnline(u, "08:00");
		Map<String, Object> row = row(id);
		assertThat((String) row.get("meet_url")).startsWith("https://meet.google.com/");
		assertThat((String) row.get("google_event_id")).startsWith("evt-");
		var call = GoogleApiStub.calls("POST", "/events").get(0);
		assertThat(call.body()).contains("\"requestId\":\"" + id + "\"").contains("\"timeZone\":\"America/Sao_Paulo\"")
				.contains("\"dateTime\":\"" + at(monday(0), "08:00") + "\"");
		assertThat(GoogleApiStub.calls("POST", "/token").get(0).body()).contains("refresh_token=rt-");
	}

	@Test
	void theResponseAlreadyCarriesTheLinkAndMarksItAsAutomatic() throws Exception {
		Setup u = setup(true);
		book(u, at(monday(0), "08:00"), "ONLINE").andExpect(status().isOk()).andExpect(jsonPath("$.meetAuto").value(true))
				.andExpect(jsonPath("$.meetUrl").value(org.hamcrest.Matchers.startsWith("https://meet.google.com/")));
	}

	@Test
	void anInPersonSessionOrAnUnconnectedAccountNeverCallsGoogle() throws Exception {
		Setup connected = setup(true);
		book(connected, at(monday(0), "08:00"), "IN_PERSON").andExpect(status().isOk()).andExpect(jsonPath("$.meetUrl").value((Object) null));
		Setup none = setup(false);
		book(none, at(monday(0), "09:00"), "ONLINE").andExpect(status().isOk()).andExpect(jsonPath("$.meetUrl").value((Object) null))
				.andExpect(jsonPath("$.meetAuto").value(false));
		assertThat(GoogleApiStub.calls()).isEmpty();
	}

	@Test
	void aBrokenConnectionIsNotUsed() throws Exception {
		Setup u = setup(false);
		connect(u.session(), "BROKEN");
		book(u, at(monday(0), "08:00"), "ONLINE").andExpect(status().isOk());
		assertThat(GoogleApiStub.calls()).isEmpty();
	}

	@Test
	void aTemporaryGoogleFailureNeverUndoesTheSession() throws Exception {
		Setup u = setup(true);
		GoogleApiStub.script("POST", "/events", 503, "{}");
		book(u, at(monday(0), "08:00"), "ONLINE").andExpect(status().isOk()).andExpect(jsonPath("$.meetUrl").value((Object) null));
		assertThat(jdbc.queryForObject("SELECT status::text FROM google_connections WHERE tenant_id = ?", String.class,
				u.session().tenant().getId())).isEqualTo("CONNECTED");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM appointments WHERE tenant_id = ?", Integer.class, u.session().tenant().getId())).isEqualTo(1);
	}

	@Test
	void revokedAccessMarksTheConnectionBrokenAndKeepsTheSession() throws Exception {
		Setup u = setup(true);
		GoogleApiStub.script("POST", "/token", 400, "{\"error\":\"invalid_grant\"}");
		book(u, at(monday(0), "08:00"), "ONLINE").andExpect(status().isOk()).andExpect(jsonPath("$.meetUrl").value((Object) null));
		assertThat(jdbc.queryForObject("SELECT status::text FROM google_connections WHERE tenant_id = ?", String.class,
				u.session().tenant().getId())).isEqualTo("BROKEN");
		GoogleApiStub.reset();
		book(u, at(monday(0), "09:00"), "ONLINE").andExpect(status().isOk());
		assertThat(GoogleApiStub.calls()).isEmpty();
	}

	// ───────────── editar ─────────────

	@Test
	void switchingToInPersonDeletesTheEventAndClearsTheLink() throws Exception {
		Setup u = setup(true);
		String id = bookOnline(u, "08:00");
		String event = (String) row(id).get("google_event_id");
		patchAppt(u, id, "", "{\"modality\":\"IN_PERSON\"}").andExpect(status().isOk()).andExpect(jsonPath("$.meetUrl").value((Object) null));
		assertThat(row(id)).containsEntry("meet_url", null).containsEntry("google_event_id", null);
		assertThat(GoogleApiStub.calls("DELETE", "/events/" + event)).hasSize(1);
	}

	@Test
	void aLinkPastedByHandWinsOverTheAutomaticOne() throws Exception {
		Setup u = setup(true);
		String id = bookOnline(u, "08:00");
		String event = (String) row(id).get("google_event_id");
		patchAppt(u, id, "", "{\"meetUrl\":\"https://meet.google.com/aaa-bbbb-ccc\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.meetUrl").value("https://meet.google.com/aaa-bbbb-ccc")).andExpect(jsonPath("$.meetAuto").value(false));
		assertThat(row(id)).containsEntry("meet_url", "https://meet.google.com/aaa-bbbb-ccc").containsEntry("google_event_id", null);
		assertThat(GoogleApiStub.calls("DELETE", "/events/" + event)).hasSize(1);
	}

	@Test
	void becomingOnlineOrConfirmedCreatesTheLink() throws Exception {
		Setup u = setup(true);
		String body = book(u, at(monday(0), "08:00"), "IN_PERSON").andReturn().getResponse().getContentAsString();
		String id = JsonPath.read(body, "$.id");
		assertThat(row(id).get("meet_url")).isNull();
		patchAppt(u, id, "", "{\"modality\":\"ONLINE\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.meetUrl").value(org.hamcrest.Matchers.startsWith("https://meet.google.com/")));
	}

	@Test
	void approvingAnOnlineRequestCreatesTheEventBeforeAnswering() throws Exception {
		Setup u = setup(true);
		String id = pendingOnline(u, "08:00");
		postTo(u, id, "/approve", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"))
				.andExpect(jsonPath("$.meetUrl").value(org.hamcrest.Matchers.startsWith("https://meet.google.com/")));
		assertThat(row(id).get("google_event_id")).isNotNull();
	}

	@Test
	void approvingWithAPastedLinkDoesNotCallGoogle() throws Exception {
		Setup u = setup(true);
		String id = pendingOnline(u, "08:00");
		postTo(u, id, "/approve", "{\"meetUrl\":\"https://meet.google.com/aaa-bbbb-ccc\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.meetAuto").value(false));
		assertThat(GoogleApiStub.calls("POST", "/events")).isEmpty();
	}

	// ───────────── remarcar e cancelar ─────────────

	@Test
	void reschedulingMovesTheEvent() throws Exception {
		Setup u = setup(true);
		String id = bookOnline(u, "08:00");
		String event = (String) row(id).get("google_event_id");
		postTo(u, id, "/reschedule", "{\"startsAt\":\"" + at(monday(0), "09:00") + "\"}").andExpect(status().isOk());
		var moves = GoogleApiStub.calls("PATCH", "/events/" + event);
		assertThat(moves).hasSize(1);
		assertThat(moves.get(0).body()).contains("\"dateTime\":\"" + at(monday(0), "09:00") + "\"");
		assertThat(row(id).get("google_event_id")).isEqualTo(event);
	}

	@Test
	void anEventGoneFromGoogleClearsTheLinkOnReschedule() throws Exception {
		Setup u = setup(true);
		String id = bookOnline(u, "08:00");
		GoogleApiStub.script("PATCH", "/events/", 404, "{}");
		postTo(u, id, "/reschedule", "{\"startsAt\":\"" + at(monday(0), "09:00") + "\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.meetUrl").value((Object) null));
		assertThat(row(id)).containsEntry("meet_url", null).containsEntry("google_event_id", null);
	}

	@Test
	void aGoogleFailureOnRescheduleStillReschedules() throws Exception {
		Setup u = setup(true);
		String id = bookOnline(u, "08:00");
		GoogleApiStub.script("PATCH", "/events/", 503, "{}");
		postTo(u, id, "/reschedule", "{\"startsAt\":\"" + at(monday(0), "09:00") + "\"}").andExpect(status().isOk());
		assertThat(row(id).get("google_event_id")).isNotNull();
	}

	@Test
	void cancellingDeletesTheEventAndClearsTheLink() throws Exception {
		Setup u = setup(true);
		String id = bookOnline(u, "08:00");
		String event = (String) row(id).get("google_event_id");
		patchAppt(u, id, "/cancel", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"))
				.andExpect(jsonPath("$.meetUrl").value((Object) null));
		assertThat(row(id)).containsEntry("meet_url", null).containsEntry("google_event_id", null);
		assertThat(GoogleApiStub.calls("DELETE", "/events/" + event)).hasSize(1);
	}

	@Test
	void aTemporaryFailureOnDeleteKeepsTheReferenceToTryAgainLater() throws Exception {
		Setup u = setup(true);
		String id = bookOnline(u, "08:00");
		GoogleApiStub.script("DELETE", "/events/", 503, "{}");
		patchAppt(u, id, "/cancel", "{}").andExpect(status().isOk());
		assertThat(row(id).get("google_event_id")).isNotNull();
	}

	// ───────────── gerar o link à parte ─────────────

	@Test
	void generatingTheLinkNeedsAConnectedAccount() throws Exception {
		Setup u = setup(false);
		String id = bookInPersonThenOnline(u);
		postTo(u, id, "/meet", "").andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.error.message").value("Conecte a conta Google em Configurações para gerar o link"));
	}

	private String bookInPersonThenOnline(Setup u) throws Exception {
		String body = book(u, at(monday(0), "08:00"), "ONLINE").andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	@Test
	void generatesTheLinkOfAnOnlineConfirmedSessionThatHasNone() throws Exception {
		Setup u = setup(false);
		String id = bookInPersonThenOnline(u);
		connect(u.session(), "CONNECTED");
		postTo(u, id, "/meet", "").andExpect(status().isOk()).andExpect(jsonPath("$.meetAuto").value(true))
				.andExpect(jsonPath("$.meetUrl").value(org.hamcrest.Matchers.startsWith("https://meet.google.com/")));
	}

	@Test
	void generatingTwiceOrForAnInPersonSessionIsAConflict() throws Exception {
		Setup u = setup(true);
		String online = bookOnline(u, "08:00");
		postTo(u, online, "/meet", "").andExpect(status().isConflict())
				.andExpect(jsonPath("$.error.message").value("Esta sessão já tem um link"));
		String body = book(u, at(monday(0), "09:00"), "IN_PERSON").andReturn().getResponse().getContentAsString();
		postTo(u, JsonPath.read(body, "$.id"), "/meet", "").andExpect(status().isConflict())
				.andExpect(jsonPath("$.error.message").value("Só uma sessão online confirmada recebe link do Meet"));
		assertThat(GoogleApiStub.calls("POST", "/events")).hasSize(1);
	}

	@Test
	void aGoogleFailureWhileGeneratingIs503WithAFriendlyMessage() throws Exception {
		Setup u = setup(false);
		String id = bookInPersonThenOnline(u);
		connect(u.session(), "CONNECTED");
		GoogleApiStub.script("POST", "/events", 503, "{}");
		postTo(u, id, "/meet", "").andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.error.message").value("Não foi possível gerar o link agora. Tente de novo em instantes"));
	}

	@Test
	void anotherCompanysSessionIs404() throws Exception {
		Setup a = setup(true);
		Setup b = setup(true);
		String id = bookOnline(a, "08:00");
		postTo(b, id, "/meet", "").andExpect(status().isNotFound());
		patchAppt(b, id, "/cancel", "{}").andExpect(status().isNotFound());
		assertThat(GoogleApiStub.calls("DELETE", "/events/")).isEmpty();
	}

	// ───────────── conexão tardia, apagar paciente e séries ─────────────

	@Test
	void connectingTheAccountFillsInTheLinksThatWereMissing() throws Exception {
		Setup u = setup(false);
		String id = bookInPersonThenOnline(u);
		assertThat(row(id).get("meet_url")).isNull();
		// a conexão acontece pelo retorno do Google
		String state = com.jayway.jsonpath.JsonPath.<String>read(mvc.perform(post("/api/v1/integrations/google/connect")
				.header("Authorization", u.session().bearer())).andReturn().getResponse().getContentAsString(), "$.url");
		String stateParam = java.util.Arrays.stream(java.net.URI.create(state).getRawQuery().split("&")).filter(p -> p.startsWith("state="))
				.findFirst().orElseThrow().substring(6);
		mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/integrations/google/callback")
				.header("Authorization", u.session().bearer()).param("code", "c").param("state", stateParam)).andExpect(status().isFound());
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(row(id).get("meet_url")).isNotNull());
	}

	@Test
	void erasingAPatientReleasesTheirFutureEvents() throws Exception {
		Setup u = setup(true);
		String id = bookOnline(u, "08:00");
		String event = (String) row(id).get("google_event_id");
		UUID contact = jdbc.queryForObject("SELECT contact_id FROM appointments WHERE id = ?", UUID.class, UUID.fromString(id));
		mvc.perform(post("/api/v1/contacts/" + contact + "/erase").header("Authorization", u.session().bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":true}")).andExpect(status().isOk());
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(GoogleApiStub.calls("DELETE", "/events/" + event)).hasSize(1));
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(row(id)).containsEntry("google_event_id", null));
	}

	@Test
	void endingASeriesReleasesTheEventsOfTheCancelledSessions() throws Exception {
		Setup u = setup(true);
		UUID contact = jdbc.queryForObject("INSERT INTO contacts (id, tenant_id, name, phone, created_at, updated_at) VALUES "
				+ "(gen_random_uuid(), ?, 'Maria', '+5511988887777', now(), now()) RETURNING id", UUID.class, u.session().tenant().getId());
		String created = mvc.perform(post("/api/v1/appointment-series").header("Authorization", u.session().bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"contactId\":\"" + contact + "\",\"serviceId\":\"" + u.service()
						+ "\",\"weekday\":1,\"startTime\":\"08:00\",\"count\":3,\"startsOn\":\"" + monday(0) + "\",\"modality\":\"ONLINE\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		String seriesId = JsonPath.read(created, "$.seriesId");
		jdbc.update("UPDATE appointments SET google_event_id = 'evt-s-' || id::text, meet_url = 'https://meet.google.com/x' WHERE series_id = ?",
				UUID.fromString(seriesId));
		mvc.perform(post("/api/v1/appointment-series/" + seriesId + "/end").header("Authorization", u.session().bearer()))
				.andExpect(status().isOk());
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(GoogleApiStub.calls("DELETE", "/events/evt-s-")).hasSize(3));
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbc.queryForObject(
				"SELECT count(*) FROM appointments WHERE series_id = ? AND google_event_id IS NOT NULL", Integer.class, UUID.fromString(seriesId))).isZero());
	}
}
