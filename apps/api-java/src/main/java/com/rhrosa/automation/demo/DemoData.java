package com.rhrosa.automation.demo;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.engine.Zones;

/**
 * Histórico de demonstração da psicóloga: pacientes, séries semanais, cinco semanas de histórico, uma falta e dois
 * pagamentos pendentes, mais dois pedidos do link público. Tudo é relativo à data atual: o painel nunca fica vazio
 * nem com datas vencidas.
 *
 * <p>Usa JDBC de propósito (e está liberada no ArchUnit): precisa gravar com datas passadas e tudo leva o
 * {@code tenant_id} explícito. Só roda em empresas de demonstração (quem chama confere a lista).
 */
@Component
public class DemoData {

	private final JdbcClient jdbc;
	private final TransactionTemplate transactions;
	private final DemoProperties props;

	DemoData(JdbcClient jdbc, TransactionTemplate transactions, DemoProperties props) {
		this.jdbc = jdbc;
		this.transactions = transactions;
		this.props = props;
	}

	/** A empresa está em DEMO_TENANT_SLUGS? Só nelas o painel pode apagar o histórico. */
	public boolean isDemoTenant(UUID tenantId) {
		return jdbc.sql("SELECT slug FROM tenants WHERE id = ?").param(tenantId).query(String.class).optional()
				.map(props.slugs()::contains).orElse(false);
	}

	/** Apaga o histórico da empresa e recria a demonstração. Tudo numa transação: falhou, nada muda. */
	public DemoResult reset(UUID tenantId) {
		return reset(tenantId, Instant.now());
	}

	DemoResult reset(UUID tenantId, Instant now) {
		return TenantContext.runAs(tenantId, () -> transactions.execute(status -> {
			clear(tenantId);
			return new PsychologistDemo(jdbc, tenantId, now).run();
		}));
	}

	/** Apaga os dados transacionais da empresa (agendamentos, séries e contatos). */
	private void clear(UUID tenantId) {
		for (String table : List.of("appointments", "appointment_series", "contacts")) {
			jdbc.sql("DELETE FROM " + table + " WHERE tenant_id = ?").param(tenantId).update();
		}
	}

	// ---- escrita ----

	private static Timestamp ts(Instant instant) {
		return instant == null ? null : Timestamp.from(instant);
	}

	private static UUID insertContact(JdbcClient jdbc, UUID tenantId, String name, String phone, String email) {
		return jdbc.sql("INSERT INTO contacts (id, tenant_id, name, phone, email, updated_at) "
				+ "VALUES (gen_random_uuid(), ?, ?, ?, ?, now()) RETURNING id")
				.params(tenantId, name, phone, email).query(UUID.class).single();
	}

	private record AppointmentRow(UUID tenantId, UUID contactId, UUID serviceId, UUID seriesId,
			String source, Instant scheduledAt, Instant endsAt, String status, String notes, Instant cancelledAt,
			String cancelReason, String modality, String meetUrl, boolean paid, Instant createdAt) {
	}

	private static UUID insertAppointment(JdbcClient jdbc, AppointmentRow a) {
		return jdbc.sql("INSERT INTO appointments (id, tenant_id, contact_id, service_id, series_id, "
				+ "source, scheduled_at, ends_at, status, notes, cancelled_at, cancel_reason, modality, meet_url, paid, "
				+ "created_at, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, ?::uuid, "
				+ "?::\"AppointmentSource\", ?, ?, ?::\"AppointmentStatus\", ?::text, ?::timestamptz, ?::text, "
				+ "?::\"AppointmentModality\", ?::text, ?, COALESCE(?::timestamptz, now()), now()) RETURNING id")
				.params(a.tenantId(), a.contactId(), a.serviceId(), a.seriesId(), a.source(),
						ts(a.scheduledAt()), ts(a.endsAt()), a.status(), a.notes(), ts(a.cancelledAt()),
						a.cancelReason(), a.modality(), a.meetUrl(), a.paid(), ts(a.createdAt()))
				.query(UUID.class).single();
	}

	// ---- psicólogo ----

	private record Patient(String name, String phone, String email, Weekly series) {
	}

	/** Dia da semana ISO (1 = segunda), horário local e modalidade da série semanal. */
	private record Weekly(int weekday, String startTime, String modality) {
	}

	private record PendingRequest(String name, String phone, String email, String time, String modality) {
	}

	private static final List<Patient> PATIENTS = List.of(
			new Patient("Marina Alves", "+5511999990001", "marina@exemplo.com", new Weekly(1, "09:00", "IN_PERSON")),
			new Patient("Rafael Mendes", "+5511999990002", "rafael@exemplo.com", new Weekly(2, "14:00", "ONLINE")),
			new Patient("Camila Duarte", "+5511999990003", "camila@exemplo.com", new Weekly(2, "16:00", "IN_PERSON")),
			new Patient("Bruno Teixeira", "+5511999990004", "bruno@exemplo.com", new Weekly(4, "10:00", "ONLINE")),
			new Patient("Letícia Prado", "+5511999990005", "leticia@exemplo.com", new Weekly(5, "15:00", "IN_PERSON")),
			new Patient("Paulo Nogueira", "+5511999990006", "paulo@exemplo.com", null));

	/** Pedidos do link público aguardando aprovação: pacientes novos, na quarta-feira da semana que vem. */
	private static final List<PendingRequest> PENDING_REQUESTS = List.of(
			new PendingRequest("Aline Correia", "+5511999990011", "aline@exemplo.com", "10:00", "ONLINE"),
			new PendingRequest("Diego Ramos", "+5511999990012", "diego@exemplo.com", "15:00", "IN_PERSON"));

	private static final int WEEKS_BACK = 5;
	private static final int WEEKS_AHEAD = 3;

	/**
	 * Demonstração do psicólogo: pacientes, séries semanais e cinco semanas de histórico, com uma falta e dois
	 * pagamentos pendentes.
	 */
	private static final class PsychologistDemo {

		private final JdbcClient jdbc;
		private final UUID tenantId;
		private final Instant now;

		PsychologistDemo(JdbcClient jdbc, UUID tenantId, Instant now) {
			this.jdbc = jdbc;
			this.tenantId = tenantId;
			this.now = now;
		}

		DemoResult run() {
			var service = jdbc.sql("SELECT id, duration_minutes FROM services WHERE tenant_id = ? AND active "
					+ "ORDER BY sort_order LIMIT 1").param(tenantId)
					.query((rs, i) -> Map.entry(rs.getObject("id", UUID.class), rs.getInt("duration_minutes")))
					.optional().orElseThrow(() -> new IllegalStateException("A empresa não tem serviço ativo"));
			UUID serviceId = service.getKey();
			Duration duration = Duration.ofMinutes(service.getValue());
			ZoneId tz = ZoneId.of(jdbc.sql("SELECT timezone FROM tenants WHERE id = ?").param(tenantId)
					.query(String.class).single());
			LocalDate monday = mondayOf(Zones.localDate(now, tz));

			List<UUID> contacts = new ArrayList<>();
			for (Patient p : PATIENTS) {
				contacts.add(insertContact(jdbc, tenantId, p.name(), p.phone(), p.email()));
			}
			int appointments = 0;
			int series = 0;
			// A sessão mais recente já realizada de Rafael e de Bruno fica sem pagamento (dois a receber).
			List<String> leaveUnpaid = List.of("Rafael Mendes", "Bruno Teixeira");

			for (int i = 0; i < PATIENTS.size(); i++) {
				Patient p = PATIENTS.get(i);
				UUID contact = contacts.get(i);
				if (p.series() == null) {
					// Paciente avulso: uma sessão realizada e paga na semana passada.
					Instant at = Zones.toInstant(monday.minusDays(7).plusDays(2), LocalTime.of(11, 0), tz);
					insertAppointment(jdbc, new AppointmentRow(tenantId, contact, serviceId, null, "ADMIN", at,
							at.plus(duration), "COMPLETED", null, null, null, "IN_PERSON", null, true, null));
					appointments++;
					continue;
				}
				Weekly w = p.series();
				LocalDate startsOn = monday.minusDays(WEEKS_BACK * 7L).plusDays(w.weekday() - 1);
				int total = WEEKS_BACK + 1 + WEEKS_AHEAD;
				UUID seriesId = jdbc.sql("INSERT INTO appointment_series (id, tenant_id, contact_id, service_id, "
						+ "weekday, start_time, modality, starts_on, session_count) VALUES (gen_random_uuid(), ?, ?, ?, "
						+ "?, ?, ?::\"AppointmentModality\", ?, ?) RETURNING id")
						.params(tenantId, contact, serviceId, w.weekday(), w.startTime(), w.modality(),
								Date.valueOf(startsOn), total)
						.query(UUID.class).single();
				series++;

				List<Instant> starts = new ArrayList<>();
				for (int k = 0; k < total; k++) {
					starts.add(Zones.toInstant(startsOn.plusDays(k * 7L), LocalTime.parse(w.startTime()), tz));
				}
				List<Integer> past = new ArrayList<>();
				for (int k = 0; k < total; k++) {
					if (starts.get(k).plus(duration).isBefore(now)) {
						past.add(k);
					}
				}
				Integer lastPast = past.isEmpty() ? null : past.get(past.size() - 1);
				Integer noShow = p.name().equals("Camila Duarte") && !past.isEmpty()
						? past.get(Math.max(0, past.size() - 3)) : null;
				// Uma sessão futura de Marina não acontecerá (feriado), para a agenda mostrar a exceção.
				Integer holiday = null;
				if (p.name().equals("Marina Alves") && starts.get(WEEKS_BACK + 2).isAfter(now)) {
					holiday = WEEKS_BACK + 2;
				}
				String meet = w.modality().equals("ONLINE") ? "https://meet.google.com/abc-defg-hij" : null;

				for (int k = 0; k < total; k++) {
					Instant at = starts.get(k);
					boolean isPast = at.plus(duration).isBefore(now);
					String status;
					Instant cancelledAt = null;
					String reason = null;
					boolean paid = false;
					if (Integer.valueOf(k).equals(holiday)) {
						status = "CANCELLED";
						cancelledAt = now;
						reason = "Feriado";
					}
					else if (!isPast) {
						status = "CONFIRMED";
					}
					else if (Integer.valueOf(k).equals(noShow)) {
						status = "NO_SHOW";
					}
					else {
						status = "COMPLETED";
						paid = !(Integer.valueOf(k).equals(lastPast) && leaveUnpaid.contains(p.name()));
					}
					insertAppointment(jdbc, new AppointmentRow(tenantId, contact, serviceId, seriesId, "ADMIN", at,
							at.plus(duration), status, null, cancelledAt, reason, w.modality(), meet, paid, null));
					appointments++;
				}
			}

			// Link público ligado, com dois pedidos para o psicólogo aprovar ou recusar.
			jdbc.sql("UPDATE tenant_settings SET public_booking_enabled = true, updated_at = now() WHERE tenant_id = ?")
					.param(tenantId).update();
			LocalDate requestDay = monday.plusDays(7 + 2);
			for (PendingRequest r : PENDING_REQUESTS) {
				UUID contact = insertContact(jdbc, tenantId, r.name(), r.phone(), r.email());
				contacts.add(contact);
				Instant at = Zones.toInstant(requestDay, LocalTime.parse(r.time()), tz);
				insertAppointment(jdbc, new AppointmentRow(tenantId, contact, serviceId, null, "PUBLIC_LINK", at,
						at.plus(duration), "PENDING", null, null, null, r.modality(), null, false, null));
				appointments++;
			}
			return new DemoResult(contacts.size(), appointments, series);
		}

		private static LocalDate mondayOf(LocalDate date) {
			return date.minusDays(date.getDayOfWeek().getValue() - 1L);
		}
	}
}
