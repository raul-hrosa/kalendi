package com.rhrosa.automation.series;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.rhrosa.automation.engine.Zones;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.support.PostgresIT;

/** Atendimento semanal recorrente: cada data vira uma sessão independente (spec 7.5). */
class SeriesIT extends PostgresIT {

	private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	JdbcTemplate jdbc;

	private record Setup(Session session, UUID contact, UUID service) {
	}

	private Setup setup() {
		Session s = fx.sessionWithSettings();
		UUID tenant = s.tenant().getId();
		UUID service = jdbc.queryForObject("INSERT INTO services (id, tenant_id, name, duration_minutes, price, "
				+ "updated_at) VALUES (gen_random_uuid(), ?, 'Sessão', 50, 200, now()) RETURNING id", UUID.class, tenant);
		UUID contact = jdbc.queryForObject("INSERT INTO contacts (id, tenant_id, name, phone, updated_at) VALUES "
				+ "(gen_random_uuid(), ?, 'Maria Souza', '+5511999990001', now()) RETURNING id", UUID.class, tenant);
		return new Setup(s, contact, service);
	}

	/** Uma segunda-feira daqui a pelo menos 3 dias (expediente 08-12 e 13-18). */
	private static LocalDate monday() {
		LocalDate d = LocalDate.now(ZONE).plusDays(3);
		while (d.getDayOfWeek() != DayOfWeek.MONDAY) {
			d = d.plusDays(1);
		}
		return d;
	}

	private String body(Setup u, int weekday, String time, int count, LocalDate startsOn, String modality) {
		return "{\"contactId\":\"" + u.contact() + "\",\"serviceId\":\"" + u.service() + "\",\"weekday\":" + weekday
				+ ",\"startTime\":\"" + time + "\",\"count\":" + count
				+ (startsOn == null ? "" : ",\"startsOn\":\"" + startsOn + "\"")
				+ (modality == null ? "" : ",\"modality\":\"" + modality + "\"") + "}";
	}

	private ResultActions create(Setup u, String json) throws Exception {
		return mvc.perform(post("/api/v1/appointment-series").header("Authorization", u.session().bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private long count(String sql, Object... args) {
		return jdbc.queryForObject(sql, Long.class, args);
	}

	@Test
	void createsOneIndependentSessionPerWeek() throws Exception {
		Setup u = setup();
		LocalDate start = monday();

		create(u, body(u, 1, "09:00", 4, start, null)).andExpect(status().isOk())
				.andExpect(jsonPath("$.seriesId").isString()).andExpect(jsonPath("$.created", hasSize(4)))
				.andExpect(jsonPath("$.skipped", hasSize(0)))
				.andExpect(jsonPath("$.created[0].scheduledAt")
						.value(Zones.toInstant(start, LocalTime.of(9, 0), ZONE).toString().replace("Z", ".000Z")))
				.andExpect(jsonPath("$.created[3].scheduledAt").value(
						Zones.toInstant(start.plusWeeks(3), LocalTime.of(9, 0), ZONE).toString().replace("Z", ".000Z")))
				.andExpect(jsonPath("$.created[0].source").value("ADMIN"))
				.andExpect(jsonPath("$.created[0].status").value("CONFIRMED"))
				.andExpect(jsonPath("$.created[0].modality").value("IN_PERSON"))
				.andExpect(jsonPath("$.created[0].seriesId").isString());

		assertThat(count("SELECT count(*) FROM appointment_series WHERE tenant_id = ? AND session_count = 4 "
				+ "AND weekday = 1 AND start_time = '09:00' AND starts_on = ?::date", u.session().tenant().getId(),
				start.toString())).isEqualTo(1);
	}

	@Test
	void anOnlineSeriesKeepsTheModalityOnEverySession() throws Exception {
		Setup u = setup();
		create(u, body(u, 1, "10:00", 2, monday(), "ONLINE")).andExpect(status().isOk())
				.andExpect(jsonPath("$.created[0].modality").value("ONLINE"))
				.andExpect(jsonPath("$.created[1].modality").value("ONLINE"));
		assertThat(count("SELECT count(*) FROM appointment_series WHERE modality = 'ONLINE' AND tenant_id = ?",
				u.session().tenant().getId())).isEqualTo(1);
	}

	@Test
	void jumpsToTheChosenWeekdayAfterTheStartDate() throws Exception {
		Setup u = setup();
		LocalDate start = monday().plusDays(1); // terça
		create(u, body(u, 5, "09:00", 1, start, null)).andExpect(status().isOk()).andExpect(jsonPath("$.created", hasSize(1)))
				.andExpect(jsonPath("$.created[0].scheduledAt").value(
						Zones.toInstant(start.plusDays(3), LocalTime.of(9, 0), ZONE).toString().replace("Z", ".000Z")));
	}

	@Test
	void skipsBusyOutsideHoursAndPastDatesAndSaysWhy() throws Exception {
		Setup u = setup();
		LocalDate start = monday();
		// 2ª semana ocupada
		var busy = Zones.toInstant(start.plusWeeks(1), LocalTime.of(9, 0), ZONE);
		jdbc.update("INSERT INTO appointments (id, tenant_id, contact_id, service_id, source, scheduled_at, ends_at, "
				+ "status, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, 'ADMIN', ?, ?, 'CONFIRMED', now())",
				u.session().tenant().getId(), u.contact(), u.service(),
				java.sql.Timestamp.from(busy), java.sql.Timestamp.from(busy.plusSeconds(3000)));

		create(u, body(u, 1, "09:00", 3, start, null)).andExpect(status().isOk())
				.andExpect(jsonPath("$.created", hasSize(2)))
				.andExpect(jsonPath("$.skipped", hasSize(1)))
				.andExpect(jsonPath("$.skipped[0].date").value(start.plusWeeks(1).toString()))
				.andExpect(jsonPath("$.skipped[0].reason").value("BUSY"));

		// fora do expediente (20:00) e no passado
		create(u, body(u, 1, "20:00", 1, monday().plusWeeks(5), null)).andExpect(status().isOk())
				.andExpect(jsonPath("$.skipped[0].reason").value("OUTSIDE_HOURS"));
		create(u, body(u, 1, "09:00", 1, LocalDate.now(ZONE).minusWeeks(2), null)).andExpect(status().isOk())
				.andExpect(jsonPath("$.skipped[0].reason").value("PAST"));
	}

	@Test
	void whenNothingCanBeCreatedNothingIsStored() throws Exception {
		Setup u = setup();
		create(u, body(u, 1, "20:00", 2, monday(), null)).andExpect(status().isOk())
				.andExpect(jsonPath("$.seriesId").value(nullValue())).andExpect(jsonPath("$.created", hasSize(0)))
				.andExpect(jsonPath("$.skipped", hasSize(2)));
		assertThat(count("SELECT count(*) FROM appointment_series WHERE tenant_id = ?", u.session().tenant().getId()))
				.isZero();
	}

	@Test
	void validatesTheRequest() throws Exception {
		Setup u = setup();
		create(u, body(u, 8, "09:00", 4, null, null)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("weekday"));
		create(u, body(u, 1, "9h", 4, null, null)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("startTime"));
		create(u, body(u, 1, "09:00", 0, null, null)).andExpect(status().isBadRequest());
		create(u, body(u, 1, "09:00", 53, null, null)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("count"));
		create(u, "{}").andExpect(status().isBadRequest());
	}

	@Test
	void unknownInactiveOrForeignContactAndServiceAreRejected() throws Exception {
		Setup u = setup();
		create(u, body(u, 1, "09:00", 1, monday(), null).replace(u.contact().toString(), UUID.randomUUID().toString()))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.error.message").value("Contato não encontrado"));
		create(u, body(u, 1, "09:00", 1, monday(), null).replace(u.service().toString(), UUID.randomUUID().toString()))
				.andExpect(status().isNotFound());
		jdbc.update("UPDATE services SET active = false WHERE id = ?", u.service());
		create(u, body(u, 1, "09:00", 1, monday(), null)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.message").value("Este serviço está desativado"));
		Setup other = setup();
		create(other, body(u, 1, "09:00", 1, monday(), null)).andExpect(status().isNotFound());
		jdbc.update("UPDATE contacts SET erased_at = now() WHERE id = ?", other.contact());
		create(other, body(other, 1, "09:00", 1, monday(), null)).andExpect(status().isNotFound());
	}

	@Test
	void endingCancelsOnlyFutureConfirmedSessionsAndKeepsTheRest() throws Exception {
		Setup u = setup();
		String result = create(u, body(u, 1, "09:00", 4, monday(), null)).andReturn().getResponse().getContentAsString();
		String seriesId = com.jayway.jsonpath.JsonPath.read(result, "$.seriesId");
		// uma sessão já realizada e uma recusada ficam como estão
		jdbc.update("UPDATE appointments SET status = 'COMPLETED' WHERE series_id = ?::uuid AND scheduled_at = "
				+ "(SELECT min(scheduled_at) FROM appointments WHERE series_id = ?::uuid)", seriesId, seriesId);

		mvc.perform(post("/api/v1/appointment-series/" + seriesId + "/end").header("Authorization",
				u.session().bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.cancelled").value(3));

		assertThat(count("SELECT count(*) FROM appointments WHERE series_id = ?::uuid AND status = 'CANCELLED' "
				+ "AND cancel_reason = 'Atendimento recorrente encerrado' AND cancelled_at IS NOT NULL", seriesId))
				.isEqualTo(3);
		assertThat(count("SELECT count(*) FROM appointments WHERE series_id = ?::uuid AND status = 'COMPLETED'",
				seriesId)).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM appointment_series WHERE id = ?::uuid AND ended_at IS NOT NULL",
				seriesId)).isEqualTo(1);
		// encerrar de novo não faz nada de novo
		mvc.perform(post("/api/v1/appointment-series/" + seriesId + "/end").header("Authorization",
				u.session().bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.cancelled").value(0));
	}

	@Test
	void endingUnknownOrAnotherCompanysSeriesIs404() throws Exception {
		Setup mine = setup();
		Setup theirs = setup();
		String result = create(theirs, body(theirs, 1, "09:00", 1, monday(), null)).andReturn().getResponse()
				.getContentAsString();
		String foreign = com.jayway.jsonpath.JsonPath.read(result, "$.seriesId");

		mvc.perform(post("/api/v1/appointment-series/" + foreign + "/end").header("Authorization",
				mine.session().bearer())).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.message").value("Atendimento recorrente não encontrado"));
		mvc.perform(post("/api/v1/appointment-series/" + UUID.randomUUID() + "/end").header("Authorization",
				mine.session().bearer())).andExpect(status().isNotFound());
	}

	@Test
	void needsALogin() throws Exception {
		mvc.perform(post("/api/v1/appointment-series").contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isUnauthorized());
	}
}
