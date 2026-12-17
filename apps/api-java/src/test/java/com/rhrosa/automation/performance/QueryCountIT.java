package com.rhrosa.automation.performance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.support.PostgresIT;

import jakarta.persistence.EntityManagerFactory;

/**
 * Guarda contra N+1: quantos comandos SQL um endpoint dispara não pode crescer com a quantidade de registros.
 * Mede com 1 registro e com 12; os dois têm de custar o mesmo.
 */
class QueryCountIT extends PostgresIT {

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	EntityManagerFactory emf;

	private Statistics stats;

	@BeforeEach
	void enableStatistics() {
		stats = emf.unwrap(SessionFactory.class).getStatistics();
		stats.setStatisticsEnabled(true);
	}

	@AfterEach
	void disableStatistics() {
		stats.setStatisticsEnabled(false);
	}

	/** Uma empresa com {@code patients} pacientes, cada um com duas sessões, uma série e uma conversa. */
	private Session company(int patients) {
		Session s = fx.sessionWithSettings();
		UUID tenant = s.tenant().getId();
		UUID service = jdbc.queryForObject("INSERT INTO services (id, tenant_id, name, duration_minutes, price, "
				+ "updated_at) VALUES (gen_random_uuid(), ?, 'Consulta', 50, 100, now()) RETURNING id", UUID.class,
				tenant);
		UUID channel = jdbc.queryForObject("INSERT INTO channel_accounts (id, tenant_id, channel_type, external_id, "
				+ "updated_at) VALUES (gen_random_uuid(), ?, 'SIMULATOR', ?, now()) RETURNING id", UUID.class, tenant,
				"sim-" + UUID.randomUUID());
		LocalDate day = LocalDate.now().plusDays(3);
		while (day.getDayOfWeek() != DayOfWeek.MONDAY) {
			day = day.plusDays(1);
		}
		Instant base = day.atTime(12, 0).toInstant(ZoneOffset.UTC);
		for (int i = 0; i < patients; i++) {
			UUID contact = jdbc.queryForObject("INSERT INTO contacts (id, tenant_id, name, phone, created_at, "
					+ "updated_at) VALUES (gen_random_uuid(), ?, ?, ?, now(), now()) RETURNING id", UUID.class, tenant,
					"Paciente " + (char) ('A' + i), "+55119000000" + String.format("%02d", i));
			for (int k = 0; k < 2; k++) {
				var at = OffsetDateTime.ofInstant(base.plusSeconds((i * 2L + k) * 3600), ZoneOffset.UTC);
				jdbc.update("INSERT INTO appointments (id, tenant_id, contact_id, service_id, source, scheduled_at, "
						+ "ends_at, status, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, 'ADMIN', ?, ?, "
						+ "'CONFIRMED', now())", tenant, contact, service, at, at.plusMinutes(50));
			}
			jdbc.update("INSERT INTO appointment_series (id, tenant_id, contact_id, service_id, weekday, start_time, "
					+ "starts_on, session_count) VALUES (gen_random_uuid(), ?, ?, ?, 1, '09:00', current_date, 4)",
					tenant, contact, service);
			jdbc.update("INSERT INTO conversations (id, tenant_id, contact_id, channel_account_id, updated_at) "
					+ "VALUES (gen_random_uuid(), ?, ?, ?, now())", tenant, contact, channel);
		}
		return s;
	}

	private long statements(Session s, String url) throws Exception {
		// a primeira chamada esquenta caches (metadados, planos); a medida é a seguinte
		mvc.perform(get(url).header("Authorization", s.bearer())).andExpect(status().isOk());
		stats.clear();
		mvc.perform(get(url).header("Authorization", s.bearer())).andExpect(status().isOk());
		return stats.getPrepareStatementCount();
	}

	@Test
	void theContactListCostsTheSameForOneOrManyPatients() throws Exception {
		long one = statements(company(1), "/api/v1/contacts");
		long many = statements(company(12), "/api/v1/contacts");
		assertThat(many).as("comandos SQL na lista de contatos (1 vs 12 pacientes)").isEqualTo(one);
	}

	@Test
	void theAppointmentListCostsTheSameForOneOrManySessions() throws Exception {
		String window = "/api/v1/appointments?from=" + LocalDate.now() + "&to=" + LocalDate.now().plusDays(30);
		long one = statements(company(1), window);
		long many = statements(company(12), window);
		assertThat(many).as("comandos SQL na agenda (2 vs 24 sessões)").isEqualTo(one);
	}

	@Test
	void theContactDetailCostsTheSameForOneOrManySessions() throws Exception {
		Session small = company(1);
		Session big = company(12);
		String smallId = jdbc.queryForObject("SELECT id::text FROM contacts WHERE tenant_id = ? LIMIT 1", String.class,
				small.tenant().getId());
		String bigId = jdbc.queryForObject("SELECT id::text FROM contacts WHERE tenant_id = ? LIMIT 1", String.class,
				big.tenant().getId());
		jdbc.update("INSERT INTO appointments (id, tenant_id, contact_id, service_id, source, scheduled_at, ends_at, "
				+ "status, updated_at) SELECT gen_random_uuid(), tenant_id, contact_id, service_id, 'ADMIN', "
				+ "scheduled_at + (g || ' days')::interval, ends_at + (g || ' days')::interval, 'CONFIRMED', now() "
				+ "FROM appointments, generate_series(1, 8) g WHERE contact_id = ?::uuid", bigId);
		long one = statements(small, "/api/v1/contacts/" + smallId);
		long many = statements(big, "/api/v1/contacts/" + bigId);
		assertThat(many).as("comandos SQL no detalhe (2 vs 18 sessões)").isEqualTo(one);
	}

	/** Cada conversa da empresa ganha duas mensagens e uma execução do fluxo (o que a lista do painel resume). */
	private void talk(Session s) {
		UUID tenant = s.tenant().getId();
		UUID flow = jdbc.queryForObject("INSERT INTO automation_flows (id, tenant_id, key, name, updated_at) "
				+ "VALUES (gen_random_uuid(), ?, 'core_v1', 'Fluxo', now()) RETURNING id", UUID.class, tenant);
		jdbc.update("INSERT INTO messages (id, tenant_id, conversation_id, direction, sender_type, content) "
				+ "SELECT gen_random_uuid(), tenant_id, id, 'INBOUND', 'CONTACT', 'oi' FROM conversations "
				+ "WHERE tenant_id = ?", tenant);
		jdbc.update("INSERT INTO messages (id, tenant_id, conversation_id, direction, sender_type, content) "
				+ "SELECT gen_random_uuid(), tenant_id, id, 'OUTBOUND', 'BOT', 'Olá!' FROM conversations "
				+ "WHERE tenant_id = ?", tenant);
		jdbc.update("INSERT INTO automation_executions (id, tenant_id, flow_id, conversation_id, current_step, "
				+ "expires_at, updated_at) SELECT gen_random_uuid(), tenant_id, ?, id, 'MAIN_MENU', "
				+ "now() + interval '1 hour', now() FROM conversations WHERE tenant_id = ?", flow, tenant);
	}

	@Test
	void theConversationListCostsTheSameForOneOrManyConversations() throws Exception {
		Session small = company(1);
		Session big = company(12);
		talk(small);
		talk(big);
		long one = statements(small, "/api/v1/conversations");
		long many = statements(big, "/api/v1/conversations");
		assertThat(many).as("comandos SQL na lista de conversas (1 vs 12)").isEqualTo(one);
	}
}
