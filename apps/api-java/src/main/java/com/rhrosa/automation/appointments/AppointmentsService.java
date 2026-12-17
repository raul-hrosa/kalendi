package com.rhrosa.automation.appointments;

import com.rhrosa.automation.common.validation.PriceInput;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.mail.MailTemplates;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.common.web.JsonFields;
import com.rhrosa.automation.contacts.Contact;
import com.rhrosa.automation.contacts.ContactRepository;
import com.rhrosa.automation.engine.Availability;
import com.rhrosa.automation.engine.Zones;
import com.rhrosa.automation.services.ServiceOffering;
import com.rhrosa.automation.services.ServiceRepository;
import com.rhrosa.automation.tenant.PaymentRule;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.tenant.TenantSettingsRepository;

import tools.jackson.databind.JsonNode;

/** Agendamentos do painel (spec 7.6). Os avisos por e-mail ao paciente ficam em {@code PanelAppointments}. */
@Service
public class AppointmentsService {

	private static final Duration DEFAULT_WINDOW = Duration.ofDays(30);
	private static final String CANCEL_ONLY_CONFIRMED = "Só uma sessão confirmada pode ser cancelada";

	private final AppointmentRepository appointments;
	private final ServiceRepository services;
	private final ContactRepository contacts;
	private final TenantSettingsRepository settings;
	private final AgendaRules agenda;
	private final AuditService audit;
	private final TenantRepository tenants;
	private final TransactionTemplate transactions;

	AppointmentsService(AppointmentRepository appointments, ServiceRepository services, ContactRepository contacts,
			TenantSettingsRepository settings, AgendaRules agenda, AuditService audit,
			TransactionTemplate transactions, TenantRepository tenants) {
		this.tenants = tenants;
		this.appointments = appointments;
		this.services = services;
		this.contacts = contacts;
		this.settings = settings;
		this.agenda = agenda;
		this.audit = audit;
		this.transactions = transactions;
	}

	// ───────────── consulta ─────────────

	@Transactional
	public List<AppointmentView> list(AppointmentQuery query) {
		Instant now = Instant.now();
		appointments.expirePending(now, PendingRequests.TTL);
		var zone = agenda.forPanel(TenantContext.required()).timezone();
		Instant from = AppointmentQuery.bound(query.from() != null ? query.from() : Zones.localDate(now, zone).toString(),
				zone, false);
		Instant to = query.to() != null ? AppointmentQuery.bound(query.to(), zone, true) : from.plus(DEFAULT_WINDOW);
		return appointments
				.findWindow(from, to, query.statusesOrAll(), query.paid(), PageRequest.ofSize(query.limit())).stream()
				.map(AppointmentView::of).toList();
	}

	@Transactional(readOnly = true)
	public AppointmentView detail(UUID id) {
		return AppointmentView.of(find(id));
	}

	/** O que o e-mail ao paciente precisa saber; {@code email} é null quando o cadastro não tem um. */
	public record PatientNotice(String email, String whenText, boolean online, String meetUrl) {
	}

	@Transactional(readOnly = true)
	public PatientNotice patientNotice(UUID id) {
		Appointment a = find(id);
		var zone = agenda.forPanel(TenantContext.required()).timezone();
		return new PatientNotice(a.getContact().getEmail(), MailTemplates.formatWhen(a.getScheduledAt(), zone),
				a.getModality() == AppointmentModality.ONLINE, a.getMeetUrl());
	}

	/** Horários livres no dia (spec 6): a grade do expediente sem os ocupados e sem antecedência mínima. */
	@Transactional(readOnly = true)
	public Map<String, Object> availability(UUID serviceId, LocalDate date) {
		ServiceOffering service = findService(serviceId);
		var rules = agenda.forPanel(TenantContext.required());
		Instant dayStart = Zones.toInstant(date, LocalTime.MIDNIGHT, rules.timezone());
		Instant dayEnd = Zones.toInstant(date.plusDays(1), LocalTime.MIDNIGHT, rules.timezone());
		List<Instant> slots = Availability.slotsForDay(rules, date, service.getDurationMinutes(), Instant.now(),
				busy(dayStart, dayEnd));
		return Map.of("serviceId", serviceId, "date", date.toString(), "timezone", rules.timezone().getId(), "slots",
				slots.stream().map(s -> Map.of("startsAt", Iso.format(s), "time",
						Zones.formatTime(s, rules.timezone()))).toList());
	}

	/** Dias com vaga, de hoje até o horizonte da agenda. */
	@Transactional(readOnly = true)
	public Map<String, Object> availableDates(UUID serviceId) {
		ServiceOffering service = findService(serviceId);
		var rules = agenda.forPanel(TenantContext.required());
		Instant now = Instant.now();
		var range = Availability.horizonRange(rules, now);
		List<String> dates = Availability.availableDays(rules, service.getDurationMinutes(), now,
				busy(range.from(), range.to()), rules.bookingHorizonDays()).stream().map(LocalDate::toString).toList();
		return Map.of("serviceId", serviceId, "timezone", rules.timezone().getId(), "dates", dates);
	}

	/**
	 * A agenda é única por empresa: quem reserva ou remarca trava a empresa até o fim da transação, na mesma ordem
	 * do bot, para checar o conflito e gravar serem uma coisa só.
	 */
	private void lockAgenda() {
		tenants.lockById(TenantContext.required());
	}

	// ───────────── criação e edição ─────────────

	/** Criação manual (source ADMIN): valida a grade e o conflito; 409 SLOT_UNAVAILABLE. */
	@Transactional
	public AppointmentView create(CreateAppointmentRequest body) {
		lockAgenda();
		if ((body.contactId() == null) == (body.contact() == null)) {
			throw new FieldErrors().add("contactId", "Informe contactId ou contact (só um dos dois)").throwNow();
		}
		ServiceOffering service = findService(body.serviceId());
		if (!service.isActive()) {
			throw new AppException(ErrorCode.VALIDATION_FAILED, "Este serviço está desativado",
					HttpStatus.BAD_REQUEST, null);
		}
		Contact contact = resolveContact(body);
		Instant endsAt = body.startsAt().plus(Duration.ofMinutes(service.getDurationMinutes()));
		requireOnGrid(body.startsAt(), service.getDurationMinutes());
		if (!busy(body.startsAt(), endsAt).isEmpty()) {
			throw SlotConflicts.unavailable();
		}
		Appointment created = new Appointment(contact, service, AppointmentSource.ADMIN, body.startsAt(), endsAt,
				AppointmentStatus.CONFIRMED, body.notes(), body.modality());
		save(created);
		return AppointmentView.of(created);
	}

	@Transactional
	public AppointmentView update(UUID id, JsonNode body, AuthInfo auth) {
		Appointment current = find(id);
		Update change = Update.parse(body);
		if (current.getStatus() == AppointmentStatus.CANCELLED && change.status() != null) {
			throw conflict("Agendamento cancelado não muda de status; crie um novo");
		}
		AppointmentStatus next = change.status() != null ? change.status() : current.getStatus();
		if (Boolean.TRUE.equals(change.paid()) && next != AppointmentStatus.COMPLETED) {
			throw conflict("Só uma sessão realizada pode ser marcada como paga");
		}
		boolean wasPaid = current.isPaid();
		var payment = PaymentChange.of(current.getStatus(), wasPaid, next, change.paid(),
				paymentRuleOf(current, change.paid(), next), Instant.now());
		if (change.status() != null) {
			current.setStatus(change.status());
		}
		if (change.priceGiven() && !PriceInput.same(current.getPrice(), change.price())) {
			Map<String, Object> meta = new LinkedHashMap<>();
			meta.put("appointmentId", id.toString());
			meta.put("previousPrice", current.getPrice());
			meta.put("price", change.price());
			audit.record(AuditEntry.of("appointment.price_changed", auth.userId(), auth.tenantId(), null)
					.withMetadata(meta));
			current.setPrice(change.price());
		}
		// Sessão realizada: o valor de hoje fica gravado nela, e mudar o preço depois não altera o histórico.
		if (next == AppointmentStatus.COMPLETED && current.getPrice() == null) {
			current.setPrice(SessionPrices.of(current).amount());
		}
		payment.ifPresent(current::applyPayment);
		if (wasPaid != current.isPaid()) {
			Map<String, Object> meta = new LinkedHashMap<>();
			meta.put("appointmentId", id.toString());
			meta.put("paid", current.isPaid());
			meta.put("paidVia", current.getPaidVia() == null ? null : current.getPaidVia().name());
			meta.put("price", SessionPrices.of(current).amount());
			audit.record(AuditEntry.of("appointment.payment_changed", auth.userId(), auth.tenantId(), null)
					.withMetadata(meta));
		}
		if (change.notesGiven()) {
			current.setNotes(change.notes());
		}
		if (change.modality() != null) {
			current.setModality(change.modality());
		}
		if (change.meetUrlGiven()) {
			current.setMeetUrl(change.meetUrl());
		}
		return AppointmentView.of(current);
	}

	/**
	 * Remarca só esta sessão para outro horário da grade. Horário ocupado, igual ao atual, no passado ou fora da
	 * grade: 409 SLOT_UNAVAILABLE. Sessão que não está confirmada: 409 CONFLICT.
	 */
	@Transactional
	public AppointmentView reschedule(UUID id, RescheduleAppointmentRequest body) {
		lockAgenda();
		Appointment current = find(id);
		if (current.getStatus() != AppointmentStatus.CONFIRMED) {
			throw conflict("Só uma sessão confirmada pode ser remarcada");
		}
		Instant startsAt = body.startsAt();
		if (startsAt.equals(current.getScheduledAt())) {
			throw SlotConflicts.unavailable();
		}
		int minutes = current.getService().getDurationMinutes();
		Instant endsAt = startsAt.plus(Duration.ofMinutes(minutes));
		if (!onGrid(startsAt, minutes)) {
			throw SlotConflicts.unavailable();
		}
		// A própria sessão (no horário antigo) não conta como ocupação.
		boolean taken = appointments.findBusy(startsAt, endsAt, AppointmentStatus.INACTIVE).stream()
				.anyMatch(other -> !other.getId().equals(current.getId()));
		if (taken) {
			throw SlotConflicts.unavailable();
		}
		current.setSchedule(startsAt, endsAt);
		flush(current);
		return AppointmentView.of(current);
	}

	@Transactional
	public AppointmentView cancel(UUID id, String reason, AuthInfo auth) {
		Appointment current = find(id);
		AppointmentStatus previous = current.getStatus();
		if (previous != AppointmentStatus.CANCELLED && previous != AppointmentStatus.CONFIRMED) {
			throw conflict(CANCEL_ONLY_CONFIRMED);
		}
		if (previous == AppointmentStatus.CONFIRMED) {
			current.setStatus(AppointmentStatus.CANCELLED);
			current.setCancelled(Instant.now(), reason);
			Map<String, Object> meta = new LinkedHashMap<>();
			meta.put("appointmentId", id.toString());
			meta.put("previousStatus", previous.name());
			meta.put("scheduledAt", Iso.format(current.getScheduledAt()));
			if (reason != null) {
				meta.put("reason", reason);
			}
			audit.record(AuditEntry.of("appointment.cancelled", auth.userId(), auth.tenantId(), null)
					.withMetadata(meta));
		}
		return AppointmentView.of(current);
	}

	// ───────────── pedidos do link público ─────────────

	/** Aprova um pedido do link público: vira confirmada. O aviso por e-mail entra com as integrações. */
	public AppointmentView approve(UUID id, String meetUrl, AuthInfo auth) {
		return answer(id, AppointmentStatus.CONFIRMED, meetUrl, "appointment.approved", auth);
	}

	/** Recusa um pedido do link público: o horário volta a ficar livre. */
	public AppointmentView decline(UUID id, AuthInfo auth) {
		return answer(id, AppointmentStatus.DECLINED, null, "appointment.declined", auth);
	}

	/**
	 * Só um pedido ainda pendente muda; um pedido de mais de 48 horas expira antes da checagem. A expiração tem
	 * transação própria: se a resposta falhar com 409, ela já está gravada.
	 */
	private AppointmentView answer(UUID id, AppointmentStatus next, String meetUrl, String action, AuthInfo auth) {
		Instant now = Instant.now();
		transactions.executeWithoutResult(t -> appointments.expirePending(now, PendingRequests.TTL));
		return transactions.execute(t -> {
			Appointment current = find(id);
			PendingRequests.requirePending(current);
			if (next == AppointmentStatus.CONFIRMED) {
				current.setStatus(AppointmentStatus.CONFIRMED);
				if (current.getModality() == AppointmentModality.ONLINE && meetUrl != null) {
					current.setMeetUrl(meetUrl);
				}
			}
			else {
				current.setStatus(AppointmentStatus.DECLINED);
				current.setCancelled(now, null);
			}
			audit.record(AuditEntry.of(action, auth.userId(), auth.tenantId(), null)
					.withMetadata(Map.of("appointmentId", id.toString(), "scheduledAt",
							Iso.format(current.getScheduledAt()))));
			return AppointmentView.of(current);
		});
	}

	// ───────────── apoio ─────────────

	private Appointment find(UUID id) {
		return appointments.findViewById(id).orElseThrow(() -> IdPath.notFound("Agendamento"));
	}

	private ServiceOffering findService(UUID id) {
		return services.findById(id).orElseThrow(() -> IdPath.notFound("Serviço"));
	}

	private List<Availability.Busy> busy(Instant from, Instant to) {
		return appointments.findBusy(from, to, AppointmentStatus.INACTIVE).stream()
				.map(a -> new Availability.Busy(a.getScheduledAt(), a.getEndsAt())).toList();
	}

	private boolean onGrid(Instant startsAt, int minutes) {
		var rules = agenda.forPanel(TenantContext.required());
		return Availability.slotsForDay(rules, Zones.localDate(startsAt, rules.timezone()), minutes, Instant.now(),
				List.of()).contains(startsAt);
	}

	private void requireOnGrid(Instant startsAt, int minutes) {
		if (onGrid(startsAt, minutes)) {
			return;
		}
		throw new AppException(ErrorCode.VALIDATION_FAILED, "Horário fora da grade de atendimento ou no passado",
				HttpStatus.BAD_REQUEST,
				new FieldErrors().add("startsAt", "Escolha um horário da lista de disponíveis").details());
	}

	/** Contato existente (por id) ou encontrado/criado pelo telefone. */
	private Contact resolveContact(CreateAppointmentRequest body) {
		if (body.contactId() != null) {
			return contacts.findActiveById(body.contactId()).orElseThrow(() -> IdPath.notFound("Contato"));
		}
		var fresh = body.contact();
		Contact contact = contacts.findByPhone(fresh.phone()).stream().findFirst()
				.orElseGet(() -> contacts.save(new Contact(fresh.name(), fresh.phone())));
		if (contact.getName() == null) {
			contact.setName(fresh.name());
		}
		return contact;
	}

	/** Regra de pagamento do paciente, ou o padrão da empresa. Só é consultada quando pode importar. */
	private PaymentRule paymentRuleOf(Appointment current, Boolean requestedPaid, AppointmentStatus next) {
		if (requestedPaid != null || next != AppointmentStatus.COMPLETED
				|| current.getStatus() == AppointmentStatus.COMPLETED) {
			return PaymentRule.PAY_LATER;
		}
		PaymentRule own = current.getContact().getPaymentRule();
		return own != null ? own
				: settings.findById(TenantContext.required()).orElseThrow().getDefaultPaymentRule();
	}

	private void save(Appointment appointment) {
		try {
			appointments.saveAndFlush(appointment);
		}
		catch (DataAccessException e) {
			throw SlotConflicts.isConflict(e) ? SlotConflicts.unavailable() : e;
		}
	}

	private void flush(Appointment appointment) {
		try {
			appointments.flush();
		}
		catch (DataAccessException e) {
			throw SlotConflicts.isConflict(e) ? SlotConflicts.unavailable() : e;
		}
	}

	private static AppException conflict(String message) {
		return new AppException(ErrorCode.CONFLICT, message, HttpStatus.CONFLICT, null);
	}

	/** Corpo do PATCH: campo ausente é diferente de {@code null} explícito (que apaga). */
	private record Update(AppointmentStatus status, boolean notesGiven, String notes, Boolean paid,
			AppointmentModality modality, boolean meetUrlGiven, String meetUrl, boolean priceGiven, BigDecimal price) {

		static Update parse(JsonNode body) {
			FieldErrors errors = new FieldErrors();
			JsonFields in = new JsonFields(body, errors);
			if (!body.isObject()) {
				throw errors.add("", "Informe ao menos um campo").throwNow();
			}
			int known = 0;
			AppointmentStatus status = null;
			if (in.has("status")) {
				known++;
				status = oneOf(in.get("status"), errors, "status", AppointmentStatus.CONFIRMED,
						AppointmentStatus.COMPLETED, AppointmentStatus.NO_SHOW);
			}
			boolean notesGiven = in.has("notes");
			String notes = null;
			if (notesGiven) {
				known++;
				JsonNode node = in.get("notes");
				if (node.isString()) {
					notes = node.asString().trim();
					if (notes.length() > 1000) {
						errors.add("notes", "Use no máximo 1000 caracteres");
					}
				}
				else if (!node.isNull()) {
					errors.add("notes", "Valor inválido");
				}
			}
			Boolean paid = null;
			if (in.has("paid")) {
				known++;
				paid = in.bool("paid");
			}
			AppointmentModality modality = null;
			if (in.has("modality")) {
				known++;
				modality = oneOf(in.get("modality"), errors, "modality", AppointmentModality.IN_PERSON,
						AppointmentModality.ONLINE);
			}
			boolean meetUrlGiven = in.has("meetUrl");
			String meetUrl = null;
			if (meetUrlGiven) {
				known++;
				JsonNode node = in.get("meetUrl");
				if (node.isString() && MeetUrl.valid(node.asString())) {
					meetUrl = node.asString();
				}
				else if (!node.isNull()) {
					errors.add("meetUrl", MeetUrl.MESSAGE);
				}
			}
			boolean priceGiven = in.has("price");
			BigDecimal price = null;
			if (priceGiven) {
				known++;
				price = PriceInput.parse(in.get("price"), "price", errors);
			}
			if (known == 0) {
				errors.add("", "Informe ao menos um campo");
			}
			errors.throwIfAny();
			return new Update(status, notesGiven, notes, paid, modality, meetUrlGiven, meetUrl, priceGiven, price);
		}

		@SafeVarargs
		private static <E extends Enum<E>> E oneOf(JsonNode node, FieldErrors errors, String path, E... allowed) {
			if (node.isString()) {
				for (E option : allowed) {
					if (option.name().equals(node.asString())) {
						return option;
					}
				}
			}
			errors.add(path, "Valor inválido");
			return null;
		}
	}
}
