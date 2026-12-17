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
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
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

class AppointmentsIT extends PostgresIT {

	private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	JdbcTemplate jdbc;

	/** Uma segunda-feira daqui a pelo menos 3 dias: expediente 08-12 e 13-18, grade de 30 em 30. */
	private static LocalDate monday() {
		LocalDate d = LocalDate.now(ZONE).plusDays(3);
		while (d.getDayOfWeek() != DayOfWeek.MONDAY) {
			d = d.plusDays(1);
		}
		return d;
	}

	private static String at(LocalDate day, String hhmm) {
		return Zones.toInstant(day, LocalTime.parse(hhmm), ZONE).toString();
	}

	private String service(Session s, int minutes) throws Exception {
		String body = mvc.perform(post("/api/v1/services").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Consulta\",\"durationMinutes\":" + minutes + "}")).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	private UUID contact(Session s, String phone) {
		return jdbc.queryForObject("INSERT INTO contacts (id, tenant_id, name, phone, created_at, updated_at) "
				+ "VALUES (gen_random_uuid(), ?, 'Maria Silva', ?, now(), now()) RETURNING id", UUID.class,
				s.tenant().getId(), phone);
	}

	private ResultActions book(Session s, String serviceId, String startsAt, String contactJson) throws Exception {
		return mvc.perform(post("/api/v1/appointments").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content("{\"serviceId\":\"" + serviceId + "\",\"startsAt\":\""
						+ startsAt + "\"," + contactJson + "}"));
	}

	private static final String NEW_PATIENT = "\"contact\":{\"name\":\"João Souza\",\"phone\":\"+5511999990001\"}";

	private String bookedId(Session s, String serviceId, String startsAt) throws Exception {
		String body = book(s, serviceId, startsAt, NEW_PATIENT).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	private ResultActions patchAppt(Session s, String id, String path, String json) throws Exception {
		return mvc.perform(patch("/api/v1/appointments/" + id + path).header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private ResultActions postAppt(Session s, String id, String path, String json) throws Exception {
		return mvc.perform(post("/api/v1/appointments/" + id + path).header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private String pending(Session s, String serviceId, LocalDate day, String hhmm, String createdAtSql) {
		UUID contact = contact(s, "+55119" + (long) (Math.random() * 90_000_000L + 10_000_000L));
		var start = OffsetDateTime.ofInstant(Zones.toInstant(day, LocalTime.parse(hhmm), ZONE), ZoneOffset.UTC);
		return jdbc.queryForObject("INSERT INTO appointments (id, tenant_id, contact_id, service_id, source, "
				+ "scheduled_at, ends_at, status, created_at, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, "
				+ "'PUBLIC_LINK', ?, ?, 'PENDING', " + createdAtSql + ", now()) RETURNING id::text", String.class,
				s.tenant().getId(), contact, UUID.fromString(serviceId), start, start.plusMinutes(50));
	}

	@Test
	void needsALogin() throws Exception {
		mvc.perform(get("/api/v1/appointments")).andExpect(status().isUnauthorized());
	}

	// ───────────── disponibilidade ─────────────

	@Test
	void availabilityShowsTheGridWithoutTheMinimumLead() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate day = monday();
		mvc.perform(get("/api/v1/appointments/availability?serviceId=" + service + "&date=" + day)
				.header("Authorization", s.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.timezone").value("America/Sao_Paulo"))
				.andExpect(jsonPath("$.slots[0].time").value("08:00"))
				.andExpect(jsonPath("$.slots[0].startsAt").value(at(day, "08:00").replace("Z", ".000Z")))
				// 11:30 + 50 min cruzaria o almoço
				.andExpect(jsonPath("$.slots[?(@.time=='11:30')]").isEmpty())
				.andExpect(jsonPath("$.slots[?(@.time=='17:00')]").isNotEmpty());
	}

	@Test
	void availabilityDropsATakenSlotAndListsDays() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate day = monday();
		bookedId(s, service, at(day, "09:00"));
		mvc.perform(get("/api/v1/appointments/availability?serviceId=" + service + "&date=" + day)
				.header("Authorization", s.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.slots[?(@.time=='09:00')]").isEmpty())
				// a sessão de 09:00 a 09:50 também ocupa 09:30
				.andExpect(jsonPath("$.slots[?(@.time=='09:30')]").isEmpty())
				.andExpect(jsonPath("$.slots[?(@.time=='10:00')]").isNotEmpty());
		mvc.perform(get("/api/v1/appointments/available-dates?serviceId=" + service)
				.header("Authorization", s.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.dates").isNotEmpty())
				.andExpect(jsonPath("$.timezone").value("America/Sao_Paulo"));
	}

	@Test
	void availabilityForAMissingServiceIs404() throws Exception {
		Session s = fx.sessionWithSettings();
		mvc.perform(get("/api/v1/appointments/availability?serviceId=" + UUID.randomUUID() + "&date=" + monday())
				.header("Authorization", s.bearer())).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.message").value("Serviço não encontrado"));
	}

	// ───────────── criação ─────────────

	@Test
	void createsAManualAppointmentForANewPatient() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate day = monday();
		book(s, service, at(day, "09:00"), NEW_PATIENT).andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CONFIRMED")).andExpect(jsonPath("$.source").value("ADMIN"))
				.andExpect(jsonPath("$.modality").value("IN_PERSON")).andExpect(jsonPath("$.paid").value(false))
				.andExpect(jsonPath("$.meetAuto").value(false))
				.andExpect(jsonPath("$.contact.name").value("João Souza"))
				.andExpect(jsonPath("$.contact.phone").value("+5511999990001"))
				.andExpect(jsonPath("$.service.durationMinutes").value(50))
				.andExpect(jsonPath("$.scheduledAt").value(at(day, "09:00").replace("Z", ".000Z")))
				.andExpect(jsonPath("$.endsAt").value(at(day, "09:50").replace("Z", ".000Z")));
	}

	@Test
	void reusesTheContactFoundByPhone() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate day = monday();
		bookedId(s, service, at(day, "09:00"));
		bookedId(s, service, at(day, "10:00"));
		Integer contacts = jdbc.queryForObject("SELECT count(*) FROM contacts WHERE tenant_id = ?", Integer.class,
				s.tenant().getId());
		assertThat(contacts).isEqualTo(1);
	}

	@Test
	void createsForAnExistingContactById() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		UUID contact = contact(s, "+5511988880001");
		book(s, service, at(monday(), "14:00"), "\"contactId\":\"" + contact + "\"").andExpect(status().isOk())
				.andExpect(jsonPath("$.contact.id").value(contact.toString()));
	}

	@Test
	void rejectsATimeOutsideTheGrid() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		book(s, service, at(monday(), "03:00"), NEW_PATIENT).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.error.details[0].path").value("startsAt"));
	}

	@Test
	void rejectsAPastTime() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate lastMonday = LocalDate.now(ZONE).minusDays(7);
		while (lastMonday.getDayOfWeek() != DayOfWeek.MONDAY) {
			lastMonday = lastMonday.minusDays(1);
		}
		book(s, service, at(lastMonday, "09:00"), NEW_PATIENT).andExpect(status().isBadRequest());
	}

	@Test
	void anOverlapIsA409SlotUnavailable() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate day = monday();
		bookedId(s, service, at(day, "09:00"));
		book(s, service, at(day, "09:30"), "\"contact\":{\"name\":\"Ana Lima\",\"phone\":\"+5511999990002\"}")
				.andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("SLOT_UNAVAILABLE"));
	}

	@Test
	void needsExactlyOneContactReference() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		String both = "\"contactId\":\"" + UUID.randomUUID() + "\"," + NEW_PATIENT;
		book(s, service, at(monday(), "09:00"), both).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("contactId"));
		mvc.perform(post("/api/v1/appointments").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"serviceId\":\"" + service + "\",\"startsAt\":\"" + at(monday(), "09:00") + "\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("contactId"));
	}

	@Test
	void validatesThePatientNameAndPhone() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		book(s, service, at(monday(), "09:00"), "\"contact\":{\"name\":\"asd123\",\"phone\":\"11999990001\"}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[?(@.path=='contact.name')]").isNotEmpty())
				.andExpect(jsonPath("$.error.details[?(@.path=='contact.phone')]").isNotEmpty());
	}

	@Test
	void anInactiveServiceCannotBeBooked() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		jdbc.update("UPDATE services SET active = false WHERE id = ?", UUID.fromString(service));
		book(s, service, at(monday(), "09:00"), NEW_PATIENT).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.message").value("Este serviço está desativado"));
	}

	@Test
	void anUnknownContactIs404() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		book(s, service, at(monday(), "09:00"), "\"contactId\":\"" + UUID.randomUUID() + "\"")
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.error.message").value("Contato não encontrado"));
	}

	// ───────────── lista e detalhe ─────────────

	@Test
	void listsByPeriodStatusAndPaidInOrder() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate day = monday();
		String late = bookedId(s, service, at(day, "15:00"));
		String early = book(s, service, at(day, "09:00"),
				"\"contact\":{\"name\":\"Ana Lima\",\"phone\":\"+5511999990002\"}").andReturn().getResponse()
				.getContentAsString();
		mvc.perform(get("/api/v1/appointments?from=" + day + "&to=" + day).header("Authorization", s.bearer()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
				.andExpect(jsonPath("$.items[0].id").value((String) JsonPath.read(early, "$.id")))
				.andExpect(jsonPath("$.items[1].id").value(late));
		mvc.perform(get("/api/v1/appointments?from=" + day + "&to=" + day + "&status=CANCELLED,NO_SHOW")
				.header("Authorization", s.bearer())).andExpect(jsonPath("$.items.length()").value(0));
		mvc.perform(get("/api/v1/appointments?from=" + day + "&to=" + day + "&paid=true")
				.header("Authorization", s.bearer())).andExpect(jsonPath("$.items.length()").value(0));
		mvc.perform(get("/api/v1/appointments?from=" + day + "&to=" + day + "&limit=1")
				.header("Authorization", s.bearer())).andExpect(jsonPath("$.items.length()").value(1));
	}

	@Test
	void rejectsAnInvalidListFilter() throws Exception {
		Session s = fx.sessionWithSettings();
		mvc.perform(get("/api/v1/appointments?status=NOPE").header("Authorization", s.bearer()))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/appointments?from=ontem").header("Authorization", s.bearer()))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/appointments?limit=501").header("Authorization", s.bearer()))
				.andExpect(status().isBadRequest());
	}

	@Test
	void listingExpiresStalePendingRequests() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate day = monday();
		String stale = pending(s, service, day, "09:00", "now() - interval '3 days'");
		String fresh = pending(s, service, day, "14:00", "now()");
		mvc.perform(get("/api/v1/appointments?from=" + day + "&to=" + day).header("Authorization", s.bearer()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items[?(@.id=='" + stale + "')].status")
						.value("EXPIRED"))
				.andExpect(jsonPath("$.items[?(@.id=='" + fresh + "')].status").value("PENDING"));
	}

	@Test
	void detailAndIsolationBetweenCompanies() throws Exception {
		Session s = fx.sessionWithSettings();
		String id = bookedId(s, service(s, 50), at(monday(), "09:00"));
		mvc.perform(get("/api/v1/appointments/" + id).header("Authorization", s.bearer()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
		Session other = fx.sessionWithSettings();
		mvc.perform(get("/api/v1/appointments/" + id).header("Authorization", other.bearer()))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.message").value("Agendamento não encontrado"));
		patchAppt(other, id, "/cancel", "{}").andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/appointments/nao-e-uuid").header("Authorization", s.bearer()))
				.andExpect(status().isNotFound());
	}

	@Test
	void theDatabaseConstraintBehindARaceIsRecognisedAsASlotConflict() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate day = monday();
		pending(s, service, day, "09:00", "now()");
		// Duas gravações disputando o mesmo horário passam pela checagem prévia; quem barra é o banco.
		var thrown = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class,
				() -> pending(s, service, day, "09:30", "now()"));
		assertThat(SlotConflicts.isConflict(thrown)).isTrue();
		var unrelated = org.junit.jupiter.api.Assertions.assertThrows(
				org.springframework.dao.DataAccessException.class,
				() -> jdbc.update("INSERT INTO appointments (id) VALUES (gen_random_uuid())"));
		assertThat(SlotConflicts.isConflict(unrelated)).isFalse();
	}

	// ───────────── atualização ─────────────

	@Test
	void completingASessionAppliesThePatientPaymentRule() throws Exception {
		Session s = fx.sessionWithSettings();
		jdbc.update("UPDATE tenant_settings SET default_payment_rule = 'PAY_AT_SESSION' WHERE tenant_id = ?",
				s.tenant().getId());
		String id = bookedId(s, service(s, 50), at(monday(), "09:00"));
		patchAppt(s, id, "", "{\"status\":\"COMPLETED\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED")).andExpect(jsonPath("$.paid").value(true));
		assertThat(jdbc.queryForObject("SELECT paid_via::text FROM appointments WHERE id = ?", String.class,
				UUID.fromString(id))).isEqualTo("RULE");
	}

	@Test
	void thePatientRuleBeatsTheCompanyDefault() throws Exception {
		Session s = fx.sessionWithSettings();
		jdbc.update("UPDATE tenant_settings SET default_payment_rule = 'PAY_AT_SESSION' WHERE tenant_id = ?",
				s.tenant().getId());
		String id = bookedId(s, service(s, 50), at(monday(), "09:00"));
		jdbc.update("UPDATE contacts SET payment_rule = 'PAY_LATER' WHERE tenant_id = ?", s.tenant().getId());
		patchAppt(s, id, "", "{\"status\":\"COMPLETED\"}").andExpect(jsonPath("$.paid").value(false));
	}

	@Test
	void paidCanBeSetByHandOnlyOnACompletedSession() throws Exception {
		Session s = fx.sessionWithSettings();
		String id = bookedId(s, service(s, 50), at(monday(), "09:00"));
		patchAppt(s, id, "", "{\"paid\":true}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.error.code").value("CONFLICT"));
		patchAppt(s, id, "", "{\"status\":\"COMPLETED\",\"paid\":true}").andExpect(status().isOk())
				.andExpect(jsonPath("$.paid").value(true));
		assertThat(jdbc.queryForObject("SELECT paid_via::text FROM appointments WHERE id = ?", String.class,
				UUID.fromString(id))).isEqualTo("MANUAL");
		patchAppt(s, id, "", "{\"paid\":false}").andExpect(jsonPath("$.paid").value(false));
	}

	@Test
	void revertingACompletedSessionClearsThePayment() throws Exception {
		Session s = fx.sessionWithSettings();
		String id = bookedId(s, service(s, 50), at(monday(), "09:00"));
		patchAppt(s, id, "", "{\"status\":\"COMPLETED\",\"paid\":true}").andExpect(status().isOk());
		patchAppt(s, id, "", "{\"status\":\"CONFIRMED\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.paid").value(false));
	}

	@Test
	void editsNotesModalityAndMeetLink() throws Exception {
		Session s = fx.sessionWithSettings();
		String id = bookedId(s, service(s, 50), at(monday(), "09:00"));
		patchAppt(s, id, "", "{\"notes\":\"Trazer exames\",\"modality\":\"ONLINE\",\"meetUrl\":\"https://meet.example.com/abc\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.notes").value("Trazer exames"))
				.andExpect(jsonPath("$.modality").value("ONLINE"))
				.andExpect(jsonPath("$.meetUrl").value("https://meet.example.com/abc"))
				.andExpect(jsonPath("$.meetAuto").value(false));
		patchAppt(s, id, "", "{\"notes\":null,\"meetUrl\":null}").andExpect(jsonPath("$.notes").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.meetUrl").value(org.hamcrest.Matchers.nullValue()));
	}

	@Test
	void validatesTheUpdateBody() throws Exception {
		Session s = fx.sessionWithSettings();
		String id = bookedId(s, service(s, 50), at(monday(), "09:00"));
		patchAppt(s, id, "", "{}").andExpect(status().isBadRequest());
		patchAppt(s, id, "", "{\"status\":\"CANCELLED\"}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("status"));
		patchAppt(s, id, "", "{\"meetUrl\":\"http://inseguro.example.com\"}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("meetUrl"));
		patchAppt(s, id, "", "{\"meetUrl\":\"javascript:alert(1)\"}").andExpect(status().isBadRequest());
		patchAppt(s, id, "", "{\"modality\":\"HOME\"}").andExpect(status().isBadRequest());
		patchAppt(s, id, "", "{\"notes\":\"" + "x".repeat(1001) + "\"}").andExpect(status().isBadRequest());
	}

	@Test
	void aCancelledSessionKeepsItsStatus() throws Exception {
		Session s = fx.sessionWithSettings();
		String id = bookedId(s, service(s, 50), at(monday(), "09:00"));
		patchAppt(s, id, "/cancel", "{}").andExpect(status().isOk());
		patchAppt(s, id, "", "{\"status\":\"COMPLETED\"}").andExpect(status().isConflict());
		// mas ainda dá para editar as anotações
		patchAppt(s, id, "", "{\"notes\":\"remarcar\"}").andExpect(status().isOk());
	}

	// ───────────── remarcação ─────────────

	@Test
	void reschedulesOnlyThisSession() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate day = monday();
		String id = bookedId(s, service, at(day, "09:00"));
		postAppt(s, id, "/reschedule", "{\"startsAt\":\"" + at(day, "10:00") + "\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.scheduledAt").value(at(day, "10:00").replace("Z", ".000Z")))
				.andExpect(jsonPath("$.endsAt").value(at(day, "10:50").replace("Z", ".000Z")))
				.andExpect(jsonPath("$.status").value("CONFIRMED"));
	}

	@Test
	void rescheduleCanOverlapItsOwnOldSlot() throws Exception {
		Session s = fx.sessionWithSettings();
		LocalDate day = monday();
		String id = bookedId(s, service(s, 50), at(day, "09:00"));
		postAppt(s, id, "/reschedule", "{\"startsAt\":\"" + at(day, "09:30") + "\"}").andExpect(status().isOk());
	}

	@Test
	void rescheduleToTheSameTimeOrABusyOrOffGridTimeIsSlotUnavailable() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate day = monday();
		String id = bookedId(s, service, at(day, "09:00"));
		book(s, service, at(day, "14:00"), "\"contact\":{\"name\":\"Ana Lima\",\"phone\":\"+5511999990002\"}")
				.andExpect(status().isOk());
		for (String time : new String[] { "09:00", "14:00", "03:00" }) {
			postAppt(s, id, "/reschedule", "{\"startsAt\":\"" + at(day, time) + "\"}")
					.andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("SLOT_UNAVAILABLE"));
		}
	}

	@Test
	void onlyAConfirmedSessionCanBeRescheduled() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate day = monday();
		String id = bookedId(s, service, at(day, "09:00"));
		patchAppt(s, id, "", "{\"status\":\"COMPLETED\"}").andExpect(status().isOk());
		postAppt(s, id, "/reschedule", "{\"startsAt\":\"" + at(day, "10:00") + "\"}")
				.andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("CONFLICT"));
	}

	// ───────────── cancelamento ─────────────

	@Test
	void cancelsWithReasonFreesTheSlotAndAudits() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate day = monday();
		String id = bookedId(s, service, at(day, "09:00"));
		patchAppt(s, id, "/cancel", "{\"reason\":\"Paciente viajou\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"))
				.andExpect(jsonPath("$.cancelReason").value("Paciente viajou"))
				.andExpect(jsonPath("$.cancelledAt").isNotEmpty());
		assertThat(fx.auditCount("appointment.cancelled", s.user().getId())).isEqualTo(1);
		bookedId(s, service, at(day, "09:00"));
	}

	@Test
	void cancellingTwiceIsANoOpButOtherStatesAreRefused() throws Exception {
		Session s = fx.sessionWithSettings();
		String id = bookedId(s, service(s, 50), at(monday(), "09:00"));
		patchAppt(s, id, "/cancel", "").andExpect(status().isOk());
		patchAppt(s, id, "/cancel", "{}").andExpect(status().isOk());
		assertThat(fx.auditCount("appointment.cancelled", s.user().getId())).isEqualTo(1);
		String done = bookedId(s, service(s, 50), at(monday(), "14:00"));
		patchAppt(s, done, "", "{\"status\":\"COMPLETED\"}").andExpect(status().isOk());
		patchAppt(s, done, "/cancel", "{}").andExpect(status().isConflict());
	}

	@Test
	void theCancelReasonIsLimitedTo500Characters() throws Exception {
		Session s = fx.sessionWithSettings();
		String id = bookedId(s, service(s, 50), at(monday(), "09:00"));
		patchAppt(s, id, "/cancel", "{\"reason\":\"" + "x".repeat(501) + "\"}").andExpect(status().isBadRequest());
	}

	// ───────────── aprovar e recusar ─────────────

	@Test
	void approvesAPendingRequest() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		String id = pending(s, service, monday(), "09:00", "now()");
		postAppt(s, id, "/approve", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
		assertThat(fx.auditCount("appointment.approved", s.user().getId())).isEqualTo(1);
		postAppt(s, id, "/approve", "{}").andExpect(status().isConflict());
	}

	@Test
	void approvingAnOnlineRequestKeepsTheMeetLink() throws Exception {
		Session s = fx.sessionWithSettings();
		String id = pending(s, service(s, 50), monday(), "09:00", "now()");
		jdbc.update("UPDATE appointments SET modality = 'ONLINE' WHERE id = ?", UUID.fromString(id));
		postAppt(s, id, "/approve", "{\"meetUrl\":\"https://meet.example.com/xyz\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.meetUrl").value("https://meet.example.com/xyz"));
	}

	@Test
	void declinesAPendingRequestAndFreesTheSlot() throws Exception {
		Session s = fx.sessionWithSettings();
		String service = service(s, 50);
		LocalDate day = monday();
		String id = pending(s, service, day, "09:00", "now()");
		postAppt(s, id, "/decline", "").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DECLINED"))
				.andExpect(jsonPath("$.cancelledAt").isNotEmpty());
		assertThat(fx.auditCount("appointment.declined", s.user().getId())).isEqualTo(1);
		bookedId(s, service, at(day, "09:00"));
		postAppt(s, id, "/decline", "").andExpect(status().isConflict());
	}

	@Test
	void anExpiredRequestCannotBeAnswered() throws Exception {
		Session s = fx.sessionWithSettings();
		String id = pending(s, service(s, 50), monday(), "09:00", "now() - interval '3 days'");
		postAppt(s, id, "/approve", "{}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.error.message").value("Este pedido expirou e o horário foi liberado"));
	}

	@Test
	void aRequestForAConfirmedSessionCannotBeAnswered() throws Exception {
		Session s = fx.sessionWithSettings();
		String id = bookedId(s, service(s, 50), at(monday(), "09:00"));
		postAppt(s, id, "/decline", "").andExpect(status().isConflict())
				.andExpect(jsonPath("$.error.message").value("Só um pedido pendente pode ser respondido"));
	}
}
