package com.rhrosa.automation.demo;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.automation.LoadedTenant;
import com.rhrosa.automation.automation.TenantLoader;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.engine.Availability;
import com.rhrosa.automation.engine.ContactInfo;
import com.rhrosa.automation.engine.Engine;
import com.rhrosa.automation.engine.FaqItem;
import com.rhrosa.automation.engine.FlowAction;
import com.rhrosa.automation.engine.FlowContext;
import com.rhrosa.automation.engine.Inbound;
import com.rhrosa.automation.engine.MenuOption;
import com.rhrosa.automation.engine.Outbound;
import com.rhrosa.automation.engine.Ports;
import com.rhrosa.automation.engine.ServiceInfo;
import com.rhrosa.automation.engine.Steps;
import com.rhrosa.automation.engine.Zones;
import com.rhrosa.automation.messaging.OutboundFormat;

import tools.jackson.databind.json.JsonMapper;

/**
 * Histórico de demonstração (spec 10). As conversas saem de rodar o próprio motor sobre roteiros (agendar, desistir no
 * meio, tirar dúvida, pedir atendente), então mensagens, eventos do funil, resultados e agendamentos ficam iguais aos
 * de uma conversa real. Tudo é relativo à data atual: o painel nunca fica vazio nem com datas vencidas.
 *
 * <p>Usa JDBC de propósito (e está liberada no ArchUnit): precisa gravar com datas passadas e tudo leva o
 * {@code tenant_id} explícito. Só roda em empresas de demonstração (quem chama confere a lista).
 */
@Component
public class DemoData {

	static final long SEED = 20261210L;

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Pattern UUID_TEXT = Pattern.compile("^[0-9a-f-]{36}$");
	private static final List<String> FIRST = List.of("Maria", "João", "Ana", "Pedro", "Juliana", "Lucas", "Fernanda",
			"Rafael", "Camila", "Bruno", "Patrícia", "Gustavo", "Aline", "Thiago", "Beatriz", "Diego", "Larissa",
			"Marcelo");
	private static final List<String> LAST = List.of("Souza", "Oliveira", "Santos", "Lima", "Costa", "Pereira",
			"Almeida", "Ferreira", "Rodrigues", "Carvalho", "Gomes", "Martins", "Ribeiro", "Barbosa");
	private static final List<String> HUMAN_REPLIES = List.of("Olá! Aqui é a recepção. Como posso ajudar?",
			"Claro, vou verificar e já te retorno.", "Pronto! Qualquer coisa é só chamar.");

	private final JdbcClient jdbc;
	private final TenantLoader loader;
	private final TransactionTemplate transactions;
	private final DemoProperties props;

	DemoData(JdbcClient jdbc, TenantLoader loader, TransactionTemplate transactions, DemoProperties props) {
		this.jdbc = jdbc;
		this.loader = loader;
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
		return reset(tenantId, Instant.now(), SEED);
	}

	DemoResult reset(UUID tenantId, Instant now, long seed) {
		return TenantContext.runAs(tenantId, () -> transactions.execute(status -> generate(tenantId, now, seed)));
	}

	private DemoResult generate(UUID tenantId, Instant now, long seed) {
		clear(tenantId);
		String businessType = jdbc.sql("SELECT business_type::text FROM tenants WHERE id = ?").param(tenantId)
				.query(String.class).single();
		// O psicólogo não usa o bot: a demonstração é agenda, séries e financeiro.
		if (businessType.equals("PSYCHOLOGIST")) {
			return new PsychologistDemo(jdbc, tenantId, now).run();
		}
		return new ConversationDemo(tenantId, businessType, now, new DemoRandom(seed)).run();
	}

	/** Apaga os dados transacionais da empresa (contatos, conversas, mensagens, execuções, agendamentos). */
	private void clear(UUID tenantId) {
		for (String table : List.of("conversation_outcomes", "automation_events", "appointments", "appointment_series",
				"automation_executions", "messages", "conversations", "contacts", "usage_counters")) {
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

	private record AppointmentRow(UUID tenantId, UUID contactId, UUID serviceId, UUID conversationId, UUID seriesId,
			String source, Instant scheduledAt, Instant endsAt, String status, String notes, Instant cancelledAt,
			String cancelReason, String modality, String meetUrl, boolean paid, Instant createdAt) {
	}

	private static UUID insertAppointment(JdbcClient jdbc, AppointmentRow a) {
		return jdbc.sql("INSERT INTO appointments (id, tenant_id, contact_id, service_id, conversation_id, series_id, "
				+ "source, scheduled_at, ends_at, status, notes, cancelled_at, cancel_reason, modality, meet_url, paid, "
				+ "created_at, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, ?::uuid, ?::uuid, "
				+ "?::\"AppointmentSource\", ?, ?, ?::\"AppointmentStatus\", ?::text, ?::timestamptz, ?::text, "
				+ "?::\"AppointmentModality\", ?::text, ?, COALESCE(?::timestamptz, now()), now()) RETURNING id")
				.params(a.tenantId(), a.contactId(), a.serviceId(), a.conversationId(), a.seriesId(), a.source(),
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
					insertAppointment(jdbc, new AppointmentRow(tenantId, contact, serviceId, null, null, "ADMIN", at,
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
					insertAppointment(jdbc, new AppointmentRow(tenantId, contact, serviceId, null, seriesId, "ADMIN", at,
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
				insertAppointment(jdbc, new AppointmentRow(tenantId, contact, serviceId, null, null, "PUBLIC_LINK", at,
						at.plus(duration), "PENDING", null, null, null, r.modality(), null, false, null));
				appointments++;
			}
			return new DemoResult(contacts.size(), 0, 0, appointments, series);
		}

		private static LocalDate mondayOf(LocalDate date) {
			return date.minusDays(date.getDayOfWeek().getValue() - 1L);
		}
	}

	// ---- clínica e salão (conversas geradas pelo motor) ----

	private enum Kind {
		BOOKED, ABANDON_SERVICE, ABANDON_DAY, ABANDON_TIME, ABANDON_CONFIRM, FAQ, FAQ_UNANSWERED, HANDOFF,
		INVALID_HANDOFF
	}

	private static final List<Kind> MIX_CLINIC = List.of(Kind.BOOKED, Kind.BOOKED, Kind.BOOKED, Kind.BOOKED,
			Kind.BOOKED, Kind.BOOKED, Kind.BOOKED, Kind.BOOKED, Kind.BOOKED, Kind.ABANDON_SERVICE, Kind.ABANDON_DAY,
			Kind.ABANDON_DAY, Kind.ABANDON_TIME, Kind.ABANDON_TIME, Kind.ABANDON_CONFIRM, Kind.FAQ, Kind.FAQ, Kind.FAQ,
			Kind.FAQ, Kind.FAQ_UNANSWERED, Kind.HANDOFF, Kind.HANDOFF, Kind.HANDOFF, Kind.INVALID_HANDOFF, Kind.BOOKED);
	private static final List<Kind> MIX_SMALL = List.of(Kind.BOOKED, Kind.BOOKED, Kind.BOOKED, Kind.BOOKED,
			Kind.ABANDON_TIME, Kind.FAQ, Kind.FAQ, Kind.HANDOFF, Kind.ABANDON_DAY, Kind.BOOKED);

	/** Próxima entrada do roteiro, olhando a última resposta do bot. {@code null} = o contato some. */
	@FunctionalInterface
	private interface Script {
		Inbound next(String state, Outbound last, DemoRandom random);
	}

	private record Contact(UUID id, String name, String phone, boolean known) {
	}

	/** O relógio da conversa: avança de 15 a 120 segundos a cada mensagem. */
	private static final class Clock {

		Instant now;

		Clock(Instant start) {
			this.now = start;
		}

		void tick(DemoRandom r) {
			now = now.plusSeconds(r.integer(15, 120));
		}
	}

	private final class ConversationDemo {

		private final UUID tenantId;
		private final String businessType;
		private final Instant now;
		private final DemoRandom r;
		private final List<Availability.Busy> busy = new ArrayList<>();
		private int messages;
		private int appointments;

		ConversationDemo(UUID tenantId, String businessType, Instant now, DemoRandom r) {
			this.tenantId = tenantId;
			this.businessType = businessType;
			this.now = now;
			this.r = r;
		}

		DemoResult run() {
			LoadedTenant loaded = loader.load(tenantId);
			UUID channelId = jdbc.sql("SELECT id FROM channel_accounts WHERE tenant_id = ? "
					+ "AND channel_type = 'SIMULATOR' LIMIT 1").param(tenantId).query(UUID.class).single();
			UUID flowId = jdbc.sql("SELECT id FROM automation_flows WHERE tenant_id = ? AND key = 'core_v1' LIMIT 1")
					.param(tenantId).query(UUID.class).single();
			boolean clinic = businessType.equals("CLINIC");
			List<Kind> mix = clinic ? MIX_CLINIC : MIX_SMALL;
			int total = mix.size();

			List<ServiceInfo> services = jdbc.sql("SELECT id, name, description, duration_minutes, price FROM services "
					+ "WHERE tenant_id = ? AND active ORDER BY sort_order").param(tenantId)
					.query((rs, i) -> new ServiceInfo(rs.getString("id"), rs.getString("name"),
							rs.getString("description"), rs.getInt("duration_minutes"), rs.getBigDecimal("price")))
					.list();
			List<FaqItem> faq = jdbc.sql("SELECT id, title, answer, keywords, source FROM faq_entries "
					+ "WHERE tenant_id = ? AND active ORDER BY sort_order").param(tenantId)
					.query((rs, i) -> new FaqItem(rs.getString("id"), rs.getString("title"), rs.getString("answer"),
							List.of((String[]) rs.getArray("keywords").getArray()),
							FaqItem.Source.valueOf(rs.getString("source"))))
					.list();

			// Contatos: cerca de 60% das conversas, então alguns voltam mais de uma vez.
			int contactCount = Math.max(3, (int) Math.round(total * 0.6));
			List<Contact> contacts = new ArrayList<>();
			for (int i = 0; i < contactCount; i++) {
				String name = r.pick(FIRST) + " " + r.pick(LAST);
				String phone = "+55119" + String.valueOf(10000000 + i * 7919 + r.integer(0, 999)).substring(0, 8);
				boolean known = r.next() < 0.3;
				UUID id = insertContact(jdbc, tenantId, known ? name : null, phone, null);
				contacts.add(new Contact(id, name, phone, known));
			}

			// As últimas conversas são de agora há pouco: aparecem abertas (com o bot ou aguardando humano).
			List<Kind> recentKinds = clinic
					? List.of(Kind.ABANDON_DAY, Kind.HANDOFF, Kind.ABANDON_TIME, Kind.INVALID_HANDOFF)
					: List.of(Kind.HANDOFF, Kind.ABANDON_TIME);
			List<Kind> kinds = new ArrayList<>();
			List<Instant> starts = new ArrayList<>();
			for (int i = 0; i < total; i++) {
				kinds.add(i >= total - recentKinds.size() ? recentKinds.get(i - (total - recentKinds.size()))
						: mix.get(i % mix.size()));
			}
			// Do mais antigo ao mais recente, nos últimos 14 dias, em horário comercial.
			for (int i = 0; i < total; i++) {
				if (i >= total - recentKinds.size()) {
					starts.add(now.minusMillis((long) (total - i) * r.integer(25, 45) * 60_000));
					continue;
				}
				long daysAgo = Math.round((total - 1 - i) / (double) Math.max(1, total - 1) * 13);
				LocalDate day = now.minus(Duration.ofDays(daysAgo)).atZone(ZoneOffset.UTC).toLocalDate();
				// 08:00–17:59 em UTC−3
				Instant t = day.atTime(11 + r.integer(0, 9), r.integer(0, 59)).toInstant(ZoneOffset.UTC);
				starts.add(t.isAfter(now.minus(Duration.ofMinutes(15)))
						? now.minus(Duration.ofMinutes(r.integer(20, 90))) : t);
			}

			Map<UUID, UUID> openByContact = new HashMap<>();
			int conversations = 0;
			for (int i = 0; i < total; i++) {
				conversation(loaded, channelId, flowId, services, faq, kinds.get(i), contacts.get(i % contactCount),
						starts.get(i), openByContact);
				conversations++;
			}

			// Agendamentos feitos pela recepção nos próximos dias (origem ADMIN).
			int adminCount = clinic ? 6 : 3;
			for (int k = 0; k < adminCount && !services.isEmpty(); k++) {
				ServiceInfo service = r.pick(services);
				List<LocalDate> days = Availability.availableDays(loaded.rules(), service.durationMinutes(), now, busy, 7);
				if (days.isEmpty()) {
					break;
				}
				LocalDate day = r.pick(days);
				List<Instant> slots = Availability.slotsForDay(loaded.rules(), day, service.durationMinutes(), now, busy);
				Instant startsAt = r.pick(slots);
				Instant endsAt = startsAt.plus(Duration.ofMinutes(service.durationMinutes()));
				busy.add(new Availability.Busy(startsAt, endsAt));
				Contact contact = contacts.get(k % contacts.size());
				insertAppointment(jdbc, new AppointmentRow(tenantId, contact.id(), UUID.fromString(service.id()), null,
						null, "ADMIN", startsAt, endsAt, "CONFIRMED", "Agendado pela recepção por telefone", null, null,
						"IN_PERSON", null, false, now.minus(Duration.ofHours(r.integer(1, 72)))));
				if (!contact.known()) {
					jdbc.sql("UPDATE contacts SET name = ?, updated_at = now() WHERE id = ? AND tenant_id = ?")
							.params(contact.name(), contact.id(), tenantId).update();
				}
				appointments++;
			}
			return new DemoResult(contacts.size(), conversations, messages, appointments, 0);
		}

		private void conversation(LoadedTenant loaded, UUID channelId, UUID flowId, List<ServiceInfo> services,
				List<FaqItem> faq, Kind kind, Contact contact, Instant start, Map<UUID, UUID> openByContact) {
			Clock clock = new Clock(start);
			UUID conversationId = jdbc.sql("INSERT INTO conversations (id, tenant_id, contact_id, channel_account_id, "
					+ "created_at, last_message_at, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, now()) "
					+ "RETURNING id").params(tenantId, contact.id(), channelId, ts(start), ts(start))
					.query(UUID.class).single();
			UUID executionId = jdbc.sql("INSERT INTO automation_executions (id, tenant_id, flow_id, conversation_id, "
					+ "current_step, context, started_at, expires_at, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, "
					+ "'MAIN_MENU', '{}'::jsonb, ?, ?, now()) RETURNING id")
					.params(tenantId, flowId, conversationId, ts(start), ts(start)).query(UUID.class).single();
			event(executionId, conversationId, null, Steps.MAIN_MENU, "INPUT", start);

			String state = Steps.MAIN_MENU;
			FlowContext context = Engine.initialContext(false);
			Outbound last = null;
			String contactName = contact.known() ? contact.name() : null;
			boolean closed = false;
			boolean human = false;
			Script script = scriptFor(kind, loaded, contact.name());
			Ports.Catalog catalog = new Ports.Catalog() {
				@Override
				public List<ServiceInfo> listServices() {
					return services;
				}

				@Override
				public List<FaqItem> listFaq() {
					return faq;
				}
			};
			Ports.Slots slots = new Ports.Slots() {
				@Override
				public List<LocalDate> listDays(ServiceInfo service, Instant at) {
					return Availability.availableDays(loaded.rules(), service.durationMinutes(), at, busy, 10);
				}

				@Override
				public List<Instant> listTimes(ServiceInfo service, LocalDate date, Instant at) {
					return Availability.slotsForDay(loaded.rules(), date, service.durationMinutes(), at, busy);
				}
			};

			while (true) {
				Inbound input = script.next(state, last, r);
				if (input == null) {
					break;
				}
				clock.tick(r);
				if (input instanceof Inbound.Text t) {
					message(conversationId, "INBOUND", "CONTACT", "TEXT", t.text(), null, clock.now);
				}
				else if (input instanceof Inbound.Option o) {
					message(conversationId, "INBOUND", "CONTACT", "OPTION_REPLY", o.title(),
							Map.of("kind", "option", "optionId", o.optionId(), "title", o.title()), clock.now);
				}
				Instant turnTime = clock.now;
				Ports.Booking booking = request -> {
					Instant startsAt = request.startsAt();
					Instant endsAt = request.endsAt();
					if (busy.stream().anyMatch(b -> startsAt.isBefore(b.end()) && b.start().isBefore(endsAt))) {
						return Ports.BookingResult.failed(Ports.BookingResult.Reason.SLOT_TAKEN);
					}
					busy.add(new Availability.Busy(startsAt, endsAt));
					boolean past = endsAt.isBefore(now);
					String status = past ? (r.next() < 0.85 ? "COMPLETED" : "NO_SHOW")
							: (r.next() < 0.08 ? "CANCELLED" : "CONFIRMED");
					UUID id = insertAppointment(jdbc, new AppointmentRow(tenantId, contact.id(),
							UUID.fromString(request.serviceId()), conversationId, null, "BOT", startsAt, endsAt, status,
							null, status.equals("CANCELLED") ? turnTime : null, null, "IN_PERSON", null, false, turnTime));
					appointments++;
					return Ports.BookingResult.booked(id.toString());
				};
				Steps.Result result = Engine.step(new Steps.Args(state, context, input, turnTime, loaded.info(),
						new ContactInfo(contactName), new Ports.Deps(catalog, slots, booking)));

				for (FlowAction action : result.actions()) {
					switch (action) {
						case FlowAction.SetContactName n -> {
							contactName = n.name();
							jdbc.sql("UPDATE contacts SET name = ?, updated_at = now() WHERE id = ? AND tenant_id = ?")
									.params(n.name(), contact.id(), tenantId).update();
						}
						case FlowAction.Outcome o -> jdbc.sql("INSERT INTO conversation_outcomes (id, tenant_id, "
								+ "conversation_id, execution_id, module_key, type, ref_id, created_at) "
								+ "VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, ?::uuid, ?)")
								.params(tenantId, conversationId, executionId, o.moduleKey().key(),
										o.outcomeType().key(),
										o.refId() != null && UUID_TEXT.matcher(o.refId()).matches() ? o.refId() : null,
										ts(turnTime))
								.update();
						case FlowAction.Handoff h -> human = true;
						case FlowAction.Close c -> closed = true;
						case FlowAction.Restart x -> {
						}
					}
				}
				if (!result.state().equals(state)) {
					event(executionId, conversationId, state, result.state(), human ? "HANDOFF" : "INPUT", turnTime);
				}
				for (Outbound reply : result.replies()) {
					clock.tick(r);
					message(conversationId, "OUTBOUND", "BOT", OutboundFormat.type(reply).name(),
							OutboundFormat.plainText(reply), OutboundFormat.payload(reply), clock.now);
				}
				state = result.state();
				context = result.context();
				last = result.replies().isEmpty() ? null : result.replies().get(result.replies().size() - 1);
				if (Steps.isTerminal(state)) {
					break;
				}
			}

			// Transferidas antigas: um atendente respondeu e encerrou. As recentes ficam aguardando.
			boolean recent = now.toEpochMilli() - clock.now.toEpochMilli() < 2 * 86_400_000L;
			if (human && !recent) {
				for (String text : HUMAN_REPLIES.subList(0, r.integer(1, 3))) {
					clock.tick(r);
					message(conversationId, "OUTBOUND", "HUMAN", "TEXT", text, Map.of("type", "text", "text", text),
							clock.now);
				}
				closed = true;
			}
			// Uma conversa aberta por contato (índice parcial): a mais nova fica aberta e a anterior é encerrada.
			// Conversas antigas paradas no bot também são encerradas.
			boolean stale = now.toEpochMilli() - clock.now.toEpochMilli() > 6 * 3_600_000L;
			if (!closed && stale && !human) {
				closed = true;
			}
			if (!closed) {
				UUID previous = openByContact.get(contact.id());
				if (previous != null) {
					jdbc.sql("UPDATE conversations SET status = 'CLOSED', closed_at = ?, mode = 'BOT', updated_at = now() "
							+ "WHERE id = ? AND tenant_id = ?").params(ts(start), previous, tenantId).update();
				}
				openByContact.put(contact.id(), conversationId);
			}

			int inactivity = loaded.inactivityTimeoutMinutes();
			boolean expired = !Steps.isTerminal(state)
					&& now.toEpochMilli() - clock.now.toEpochMilli() > inactivity * 60_000L;
			String executionStatus = Steps.isTerminal(state) || closed ? (expired ? "EXPIRED" : "COMPLETED")
					: (expired ? "EXPIRED" : "ACTIVE");
			jdbc.sql("UPDATE automation_executions SET current_step = ?, context = ?::jsonb, "
					+ "status = ?::\"ExecutionStatus\", expires_at = ?, updated_at = now() WHERE id = ? AND tenant_id = ?")
					.params(state, JSON.writeValueAsString(context), executionStatus,
							ts(clock.now.plus(Duration.ofMinutes(inactivity))), executionId, tenantId)
					.update();
			if (closed) {
				clock.tick(r);
				message(conversationId, "OUTBOUND", "SYSTEM", "TEXT", "Conversa encerrada.",
						Map.of("type", "text", "text", "Conversa encerrada."), clock.now);
			}
			jdbc.sql("UPDATE conversations SET last_message_at = ?, last_inbound_at = ?, "
					+ "status = ?::\"ConversationStatus\", closed_at = ?::timestamptz, mode = ?::\"ConversationMode\", "
					+ "handed_off_at = ?::timestamptz, updated_at = now() WHERE id = ? AND tenant_id = ?")
					.params(ts(clock.now), ts(clock.now), closed ? "CLOSED" : "OPEN", closed ? ts(clock.now) : null,
							human && !closed ? "HUMAN" : "BOT", human ? ts(clock.now) : null, conversationId, tenantId)
					.update();
		}

		private void event(UUID executionId, UUID conversationId, String from, String to, String reason, Instant at) {
			jdbc.sql("INSERT INTO automation_events (id, tenant_id, execution_id, conversation_id, from_step, to_step, "
					+ "reason, created_at) VALUES (gen_random_uuid(), ?, ?, ?, ?::text, ?, ?::\"EventReason\", ?)")
					.params(tenantId, executionId, conversationId, from, to, reason, ts(at)).update();
		}

		private void message(UUID conversationId, String direction, String sender, String type, String content,
				Object payload, Instant at) {
			jdbc.sql("INSERT INTO messages (id, tenant_id, conversation_id, direction, sender_type, message_type, content, "
					+ "payload, delivery_status, created_at) VALUES (gen_random_uuid(), ?, ?, ?::\"MessageDirection\", "
					+ "?::\"SenderType\", ?::\"MessageType\", ?, ?::jsonb, ?::\"DeliveryStatus\", ?)")
					.params(tenantId, conversationId, direction, sender, type, content,
							payload == null ? null : JSON.writeValueAsString(payload),
							direction.equals("INBOUND") ? "DELIVERED" : "SENT", ts(at))
					.update();
			messages++;
		}
	}

	private static List<MenuOption> optionsOf(Outbound reply) {
		return switch (reply) {
			case null -> List.of();
			case Outbound.Buttons b -> b.buttons().stream().map(x -> new MenuOption(x.id(), x.title())).toList();
			case Outbound.Choices c -> c.items().stream().map(x -> new MenuOption(x.id(), x.title())).toList();
			case Outbound.Plain p -> List.of();
		};
	}

	private static Inbound option(MenuOption o) {
		return o == null ? null : new Inbound.Option(o.id(), o.title());
	}

	private static Inbound byTitle(Outbound last, String regex) {
		Pattern p = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
		return option(optionsOf(last).stream().filter(o -> p.matcher(o.title()).find()).findFirst().orElse(null));
	}

	private static Inbound choose(Outbound last, DemoRandom r, String avoid) {
		Pattern skip = avoid == null ? null : Pattern.compile(avoid);
		List<MenuOption> options = optionsOf(last).stream().filter(o -> skip == null || !skip.matcher(o.title()).find())
				.toList();
		if (options.isEmpty()) {
			return null;
		}
		return option(r.pick(options.subList(0, Math.min(6, options.size()))));
	}

	private static String stopState(Kind kind) {
		return switch (kind) {
			case ABANDON_SERVICE -> "scheduling.SERVICE_SELECTION";
			case ABANDON_DAY -> "scheduling.DATE_SELECTION";
			case ABANDON_TIME -> "scheduling.TIME_SELECTION";
			case ABANDON_CONFIRM -> "scheduling.CONFIRMATION";
			default -> null;
		};
	}

	private static Script scriptFor(Kind kind, LoadedTenant loaded, String contactName) {
		String stopAt = stopState(kind);
		int[] turns = { 0 };
		return (state, last, r) -> {
			turns[0]++;
			if (turns[0] == 1) {
				return new Inbound.Text(r.pick(List.of("Oi", "Olá", "Bom dia", "Boa tarde", "oi, tudo bem?")));
			}
			if (turns[0] > 12) {
				return null;
			}
			switch (kind) {
				case FAQ:
					if (state.equals("MAIN_MENU")) {
						return byTitle(last, "dúvidas");
					}
					return state.equals("faq.TOPIC_LIST") ? choose(last, r, "Outra pergunta") : null;
				case FAQ_UNANSWERED:
					return switch (state) {
						case "MAIN_MENU" -> byTitle(last, "dúvidas");
						case "faq.TOPIC_LIST" -> byTitle(last, "Outra pergunta");
						case "faq.FREE_TEXT" -> new Inbound.Text(r.pick(List.of("Vocês fazem exame de sangue?",
								"Tem estacionamento gratuito?", "Atendem criança?")));
						case "faq.NO_MATCH" -> byTitle(last, "atendente");
						default -> null;
					};
				case HANDOFF:
					return state.equals("MAIN_MENU") ? byTitle(last, "atendente") : null;
				case INVALID_HANDOFF:
					if (state.equals("MAIN_MENU") && turns[0] <= 4) {
						return new Inbound.Text(
								r.pick(List.of("quanto tempo demora o resultado", "hmm", "preciso remarcar")));
					}
					return byTitle(last, "atendente");
				default:
					if (state.equals(stopAt)) {
						return null;
					}
					return switch (state) {
						case "MAIN_MENU" -> {
							Inbound appointment = byTitle(last, Pattern.quote(loaded.info().vocabulary().appointment()));
							yield appointment != null ? appointment : byTitle(last, "agendar");
						}
						case "scheduling.CUSTOMER_NAME" -> new Inbound.Text(contactName);
						case "scheduling.CONFIRMATION" -> byTitle(last, "Confirmar");
						case "scheduling.COMPLETED" -> r.next() < 0.5 ? byTitle(last, "Encerrar") : null;
						case "scheduling.TIME_SELECTION" -> choose(last, r, "Ver mais");
						case "scheduling.DATE_SELECTION" -> {
							// Prefere dias mais à frente, para haver agendamentos futuros no painel.
							List<MenuOption> days = optionsOf(last);
							yield days.isEmpty() ? null
									: option(days.get(r.integer(Math.max(0, days.size() - 6), days.size() - 1)));
						}
						default -> choose(last, r, null);
					};
			}
		};
	}
}
