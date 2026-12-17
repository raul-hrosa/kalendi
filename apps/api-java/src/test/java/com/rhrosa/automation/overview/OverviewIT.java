package com.rhrosa.automation.overview;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.rhrosa.automation.engine.Zones;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.support.PostgresIT;

/** Visão geral do psicólogo (spec 7.7): indicadores, semana, hoje, próximas e financeiro, no fuso da empresa. */
class OverviewIT extends PostgresIT {

	private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
	private static final int PRICE_CENTS = 20_000;

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	JdbcTemplate jdbc;

	private record Company(Session session, UUID service, UUID contact) {
	}

	private Company company() {
		Session s = fx.sessionWithSettings();
		UUID tenant = s.tenant().getId();
		UUID service = jdbc.queryForObject("INSERT INTO services (id, tenant_id, name, duration_minutes, price, "
				+ "updated_at) VALUES (gen_random_uuid(), ?, 'Sessão', 50, ?, now()) RETURNING id", UUID.class, tenant,
				new BigDecimal("200.00"));
		UUID contact = jdbc.queryForObject("INSERT INTO contacts (id, tenant_id, name, phone, updated_at) VALUES "
				+ "(gen_random_uuid(), ?, 'Maria Souza', '+5511999990001', now()) RETURNING id", UUID.class, tenant);
		return new Company(s, service, contact);
	}

	private Instant at(LocalDate day, String hhmm) {
		return Zones.toInstant(day, LocalTime.parse(hhmm), ZONE);
	}

	private void session(Company c, Instant start, String status, boolean paid) {
		jdbc.update("INSERT INTO appointments (id, tenant_id, contact_id, service_id, source, scheduled_at, ends_at, "
				+ "status, paid, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, 'ADMIN', ?, ?, "
				+ "?::\"AppointmentStatus\", ?, now())", c.session().tenant().getId(), c.contact(), c.service(),
				java.sql.Timestamp.from(start), java.sql.Timestamp.from(start.plus(50, ChronoUnit.MINUTES)), status,
				paid);
	}

	private ResultActions overview(Company c) throws Exception {
		return mvc.perform(get("/api/v1/overview").header("Authorization", c.session().bearer()));
	}

	@Test
	void anEmptyCompanyHasZeroEverythingAndFullAttendance() throws Exception {
		Company c = company();
		LocalDate today = LocalDate.now(ZONE);
		LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - 1);

		overview(c).andExpect(status().isOk()).andExpect(jsonPath("$.timezone").value("America/Sao_Paulo"))
				.andExpect(jsonPath("$.kpis.sessionsToday").value(0))
				.andExpect(jsonPath("$.kpis.sessionsThisWeek").value(0))
				.andExpect(jsonPath("$.kpis.sessionsPrevWeek").value(0))
				.andExpect(jsonPath("$.kpis.attendance30d.percent").value(100))
				.andExpect(jsonPath("$.kpis.attendance30d.total").value(0))
				.andExpect(jsonPath("$.kpis.receivable.cents").value(0))
				.andExpect(jsonPath("$.weekly", hasSize(8)))
				.andExpect(jsonPath("$.weekly[0].weekStart").value(monday.minusWeeks(5).toString()))
				.andExpect(jsonPath("$.weekly[7].weekStart").value(monday.plusWeeks(2).toString()))
				.andExpect(jsonPath("$.today", hasSize(0))).andExpect(jsonPath("$.next", hasSize(0)))
				.andExpect(jsonPath("$.pendingRequests.count").value(0))
				.andExpect(jsonPath("$.finance.month").value(YearMonth.from(today).toString()))
				.andExpect(jsonPath("$.finance.receivedCents").value(0));
	}

	@Test
	void countsTheDayTheAttendanceAndTheMoneyInTheCompanysTimezone() throws Exception {
		Company c = company();
		LocalDate today = LocalDate.now(ZONE);
		Instant now = Instant.now();
		// hoje: duas confirmadas, duas realizadas (uma paga) e uma cancelada; mais um pedido pendente no futuro
		session(c, at(today, "10:00"), "CONFIRMED", false);
		session(c, at(today, "11:00"), "CONFIRMED", false);
		session(c, at(today.plusDays(2), "12:00"), "PENDING", false); // futuro: não expira
		session(c, at(today, "13:00"), "CANCELLED", false);
		session(c, at(today, "22:00"), "COMPLETED", true);
		session(c, at(today, "23:00"), "COMPLETED", false);
		// 10 dias atrás: duas realizadas pagas e uma falta
		LocalDate before = today.minusDays(10);
		session(c, at(before, "08:00"), "COMPLETED", true);
		session(c, at(before, "09:00"), "COMPLETED", true);
		session(c, at(before, "10:00"), "NO_SHOW", false);
		// depois de hoje: cinco confirmadas (a lista "próximas" mostra as 4 primeiras)
		for (int d = 1; d <= 5; d++) {
			session(c, at(today.plusDays(d), "10:00"), "CONFIRMED", false);
		}

		long completedUntilNow = java.util.stream.Stream.of(at(today, "22:00"), at(today, "23:00"),
				at(before, "08:00"), at(before, "09:00")).filter(i -> !i.isAfter(now)).count();
		long attended = completedUntilNow;
		long total = attended + 1;
		long percent = Math.round(attended * 100.0 / total);
		boolean beforeSameMonth = YearMonth.from(before).equals(YearMonth.from(today));
		long received = PRICE_CENTS * (1 + (beforeSameMonth ? 2 : 0));
		// previsão: confirmadas depois de agora, ainda neste mês
		java.util.List<Instant> confirmed = new java.util.ArrayList<>(
				java.util.List.of(at(today, "10:00"), at(today, "11:00")));
		for (int d = 1; d <= 5; d++) {
			confirmed.add(at(today.plusDays(d), "10:00"));
		}
		long forecast = confirmed.stream().filter(i -> i.isAfter(now))
				.filter(i -> YearMonth.from(i.atZone(ZONE)).equals(YearMonth.from(today))).count();

		overview(c).andExpect(status().isOk()).andExpect(jsonPath("$.kpis.sessionsToday").value(4))
				.andExpect(jsonPath("$.kpis.attendance30d.noShows").value(1))
				.andExpect(jsonPath("$.kpis.attendance30d.total").value((int) total))
				.andExpect(jsonPath("$.kpis.attendance30d.percent").value((int) percent))
				.andExpect(jsonPath("$.kpis.receivable.cents").value(PRICE_CENTS))
				.andExpect(jsonPath("$.kpis.receivable.count").value(1))
				.andExpect(jsonPath("$.today", hasSize(4)))
				.andExpect(jsonPath("$.today[0].scheduledAt").value(at(today, "10:00").toString().replace("Z", ".000Z")))
				.andExpect(jsonPath("$.today[3].status").value("COMPLETED"))
				.andExpect(jsonPath("$.today[0].contact.name").value("Maria Souza"))
				.andExpect(jsonPath("$.next", hasSize(4)))
				.andExpect(jsonPath("$.next[0].scheduledAt")
						.value(at(today.plusDays(1), "10:00").toString().replace("Z", ".000Z")))
				.andExpect(jsonPath("$.pendingRequests.count").value(1))
				.andExpect(jsonPath("$.pendingRequests.items", hasSize(1)))
				.andExpect(jsonPath("$.weekly[5].completed").value(2))
				.andExpect(jsonPath("$.finance.receivedCents").value((int) received))
				.andExpect(jsonPath("$.finance.receivableCents").value(PRICE_CENTS))
				.andExpect(jsonPath("$.finance.forecastCents").value((int) (forecast * PRICE_CENTS)));
	}

	@Test
	void aPendingRequestPastItsTimeIsExpiredBeforeCounting() throws Exception {
		Company c = company();
		LocalDate today = LocalDate.now(ZONE);
		session(c, at(today.minusDays(1), "10:00"), "PENDING", false);
		session(c, at(today.plusDays(2), "10:00"), "PENDING", false);

		overview(c).andExpect(status().isOk()).andExpect(jsonPath("$.pendingRequests.count").value(1));
	}

	@Test
	void aCompanyNeverSeesAnotherCompanysSessions() throws Exception {
		Company mine = company();
		Company theirs = company();
		LocalDate today = LocalDate.now(ZONE);
		session(theirs, at(today, "10:00"), "CONFIRMED", false);
		session(theirs, at(today, "22:00"), "COMPLETED", false);

		overview(mine).andExpect(jsonPath("$.kpis.sessionsToday").value(0))
				.andExpect(jsonPath("$.kpis.receivable.cents").value(0)).andExpect(jsonPath("$.today", hasSize(0)));
	}

	@Test
	void needsALogin() throws Exception {
		mvc.perform(get("/api/v1/overview")).andExpect(status().isUnauthorized());
	}
}
