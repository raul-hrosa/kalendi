package com.rhrosa.automation.appointments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.rhrosa.automation.engine.Zones;
import com.rhrosa.automation.mail.MailMessage;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.support.RecordingMailer;

/** O paciente é avisado por e-mail do que o psicólogo faz na agenda dele, sem motivo e sem nome no texto. */
class PatientNoticesIT extends PostgresIT {

	private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
	private static final String MEET = "https://meet.google.com/abc-defg-hij";

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	RecordingMailer mailer;

	@BeforeEach
	void clean() {
		mailer.reset();
	}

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

	private record Setup(Session session, String serviceId) {
	}

	private Setup setup() throws Exception {
		Session s = fx.sessionWithSettings();
		String body = mvc.perform(post("/api/v1/services").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Sessão\",\"durationMinutes\":50}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return new Setup(s, JsonPath.read(body, "$.id"));
	}

	/** Sessão confirmada de um paciente que já está cadastrado (com ou sem e-mail), marcada pela API. */
	private String confirmed(Setup u, String hhmm, String email) throws Exception {
		UUID contact = jdbc.queryForObject("INSERT INTO contacts (id, tenant_id, name, phone, email, created_at, "
				+ "updated_at) VALUES (gen_random_uuid(), ?, 'João Souza', ?, ?, now(), now()) RETURNING id", UUID.class,
				u.session().tenant().getId(), "+55119" + (long) (Math.random() * 90_000_000L + 10_000_000L), email);
		String body = mvc.perform(post("/api/v1/appointments").header("Authorization", u.session().bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"serviceId\":\"" + u.serviceId()
						+ "\",\"startsAt\":\"" + at(hhmm) + "\",\"contactId\":\"" + contact + "\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	private String pending(Setup u, String hhmm, String email, String modality) {
		UUID contact = jdbc.queryForObject("INSERT INTO contacts (id, tenant_id, name, phone, email, created_at, "
				+ "updated_at) VALUES (gen_random_uuid(), ?, 'Aline Correia', ?, ?, now(), now()) RETURNING id", UUID.class,
				u.session().tenant().getId(), "+55119" + (long) (Math.random() * 90_000_000L + 10_000_000L), email);
		var start = OffsetDateTime.ofInstant(Zones.toInstant(monday(), LocalTime.parse(hhmm), ZONE), ZoneOffset.UTC);
		return jdbc.queryForObject("INSERT INTO appointments (id, tenant_id, contact_id, service_id, source, "
				+ "scheduled_at, ends_at, status, modality, created_at, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, "
				+ "'PUBLIC_LINK', ?, ?, 'PENDING', ?::\"AppointmentModality\", now(), now()) RETURNING id::text",
				String.class, u.session().tenant().getId(), contact, UUID.fromString(u.serviceId()), start,
				start.plusMinutes(50), modality);
	}

	private ResultActions act(Setup u, String id, String path, String json) throws Exception {
		return mvc.perform(patch("/api/v1/appointments/" + id + path).header("Authorization", u.session().bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private ResultActions actPost(Setup u, String id, String path, String json) throws Exception {
		return mvc.perform(post("/api/v1/appointments/" + id + path).header("Authorization", u.session().bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private MailMessage mailTo(String email) {
		await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(mailer.sentTo(email)).isNotEmpty());
		return mailer.sentTo(email).get(0);
	}

	private void settle() throws Exception {
		Thread.sleep(400);
	}

	// ---- remarcar ----

	@Test
	void reschedulingTellsThePatientTheNewTime() throws Exception {
		Setup u = setup();
		String id = confirmed(u, "09:00", "paciente.remarcar@exemplo.com");
		actPost(u, id, "/reschedule", "{\"startsAt\":\"" + at("10:00") + "\"}").andExpect(status().isOk());

		MailMessage mail = mailTo("paciente.remarcar@exemplo.com");
		assertThat(mail.subject()).isEqualTo("Sua sessão foi remarcada");
		assertThat(mail.text()).contains("Sua sessão foi remarcada para ").contains("às 10:00").contains("(presencial)");
		// texto neutro: sem o nome do paciente nem do profissional
		assertThat(mail.text()).doesNotContain("João").doesNotContain("Souza");
	}

	@Test
	void anOnlineSessionCarriesItsLink() throws Exception {
		Setup u = setup();
		String id = confirmed(u, "09:00", "paciente.online@exemplo.com");
		act(u, id, "", "{\"modality\":\"ONLINE\",\"meetUrl\":\"" + MEET + "\"}").andExpect(status().isOk());
		actPost(u, id, "/reschedule", "{\"startsAt\":\"" + at("10:00") + "\"}").andExpect(status().isOk());

		MailMessage mail = mailTo("paciente.online@exemplo.com");
		assertThat(mail.text()).contains("(online)").contains("Link da sessão online: " + MEET);
	}

	@Test
	void withoutAnEmailNothingIsSentAndTheActionStillWorks() throws Exception {
		Setup u = setup();
		String id = confirmed(u, "09:00", null);
		actPost(u, id, "/reschedule", "{\"startsAt\":\"" + at("10:00") + "\"}").andExpect(status().isOk());
		settle();
		assertThat(mailer.sent()).isEmpty();
	}

	// ---- cancelar ----

	@Test
	void cancellingTellsThePatientWithoutTheReason() throws Exception {
		Setup u = setup();
		String id = confirmed(u, "09:00", "paciente.cancelar@exemplo.com");
		act(u, id, "/cancel", "{\"reason\":\"Paciente em tratamento\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"));

		MailMessage mail = mailTo("paciente.cancelar@exemplo.com");
		assertThat(mail.subject()).isEqualTo("Sua sessão foi cancelada");
		assertThat(mail.text()).contains("não acontecerá").contains("às 09:00");
		assertThat(mail.text()).doesNotContain("tratamento");
	}

	@Test
	void cancellingAgainDoesNotSendASecondEmail() throws Exception {
		Setup u = setup();
		String id = confirmed(u, "09:00", "paciente.duas@exemplo.com");
		act(u, id, "/cancel", "{}").andExpect(status().isOk());
		mailTo("paciente.duas@exemplo.com");
		act(u, id, "/cancel", "{}").andExpect(status().isOk());
		settle();
		assertThat(mailer.sentTo("paciente.duas@exemplo.com")).hasSize(1);
	}

	// ---- aprovar e recusar ----

	@Test
	void approvingTellsThePatientTheRequestWasConfirmed() throws Exception {
		Setup u = setup();
		String id = pending(u, "09:00", "paciente.aprovado@exemplo.com", "IN_PERSON");
		actPost(u, id, "/approve", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));

		MailMessage mail = mailTo("paciente.aprovado@exemplo.com");
		assertThat(mail.subject()).isEqualTo("Seu horário foi confirmado");
		assertThat(mail.text()).contains("Seu horário está confirmado para ").contains("(presencial)");
	}

	@Test
	void approvingAnOnlineRequestSendsTheLinkTheProfessionalPasted() throws Exception {
		Setup u = setup();
		String id = pending(u, "09:00", "paciente.meet@exemplo.com", "ONLINE");
		actPost(u, id, "/approve", "{\"meetUrl\":\"" + MEET + "\"}").andExpect(status().isOk());

		MailMessage mail = mailTo("paciente.meet@exemplo.com");
		assertThat(mail.text()).contains("(online)").contains("Link da sessão online: " + MEET);
	}

	@Test
	void decliningTellsThePatientWithoutAnyReason() throws Exception {
		Setup u = setup();
		String id = pending(u, "09:00", "paciente.recusado@exemplo.com", "IN_PERSON");
		actPost(u, id, "/decline", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DECLINED"));

		MailMessage mail = mailTo("paciente.recusado@exemplo.com");
		assertThat(mail.subject()).isEqualTo("Sobre o seu pedido de horário");
		assertThat(mail.text()).contains("Não foi possível confirmar o horário pedido para ")
				.contains("no mesmo endereço em que fez o pedido");
	}

	// ---- falha do provedor ----

	@Test
	void aMailProviderOutageNeverUndoesTheAction() throws Exception {
		Setup u = setup();
		String id = confirmed(u, "09:00", "paciente.fora@exemplo.com");
		mailer.failSends(true);
		act(u, id, "/cancel", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
		settle();
		assertThat(mailer.sent()).isEmpty();
	}
}
