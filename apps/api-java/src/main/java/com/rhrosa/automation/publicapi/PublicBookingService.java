package com.rhrosa.automation.publicapi;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.appointments.AgendaRules;
import com.rhrosa.automation.appointments.Appointment;
import com.rhrosa.automation.appointments.AppointmentRepository;
import com.rhrosa.automation.appointments.AppointmentSource;
import com.rhrosa.automation.appointments.AppointmentStatus;
import com.rhrosa.automation.appointments.PendingRequests;
import com.rhrosa.automation.appointments.SlotConflicts;
import com.rhrosa.automation.auth.MembershipRepository;
import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.billing.SubscriptionRepository;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.ratelimit.RateLimiter;
import com.rhrosa.automation.common.security.OpaqueToken;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.config.AppProperties;
import com.rhrosa.automation.contacts.Contact;
import com.rhrosa.automation.contacts.ContactRepository;
import com.rhrosa.automation.engine.Availability;
import com.rhrosa.automation.engine.Zones;
import com.rhrosa.automation.mail.MailDispatcher;
import com.rhrosa.automation.mail.MailTemplates;
import com.rhrosa.automation.services.ServiceOffering;
import com.rhrosa.automation.services.ServiceRepository;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.tenant.TenantSettings;
import com.rhrosa.automation.tenant.TenantSettingsRepository;

/** Link público de agendamento do psicólogo: perfil, horários livres e pedido de sessão (sem login). */
@Service
public class PublicBookingService {

	private final TenantRepository tenants;
	private final TenantSettingsRepository settings;
	private final SubscriptionRepository subscriptions;
	private final ServiceRepository services;
	private final AppointmentRepository appointments;
	private final ContactRepository contacts;
	private final MembershipRepository memberships;
	private final AgendaRules agenda;
	private final RateLimiter limiter;
	private final MailDispatcher mail;
	private final TransactionTemplate tx;
	private final String webOrigin;

	PublicBookingService(TenantRepository tenants, TenantSettingsRepository settings, SubscriptionRepository subscriptions,
			ServiceRepository services, AppointmentRepository appointments, ContactRepository contacts,
			MembershipRepository memberships, AgendaRules agenda, RateLimiter limiter, MailDispatcher mail,
			TransactionTemplate tx, AppProperties props) {
		this.tenants = tenants;
		this.settings = settings;
		this.subscriptions = subscriptions;
		this.services = services;
		this.appointments = appointments;
		this.contacts = contacts;
		this.memberships = memberships;
		this.agenda = agenda;
		this.limiter = limiter;
		this.mail = mail;
		this.tx = tx;
		this.webOrigin = props.webOrigin().toString().replaceAll("/+$", "");
	}

	/**
	 * Empresa do endereço, ou o 404 único de "agenda indisponível": mesma resposta para endereço inexistente, link
	 * desligado, empresa que não é psicólogo, empresa suspensa ou assinatura vencida.
	 */
	PublicTenant resolve(String slug) {
		Tenant tenant = tenants.findBySlug(slug).orElseThrow(PublicBookingService::unavailable);
		if (tenant.getBusinessType() != Tenant.BusinessType.PSYCHOLOGIST || tenant.getStatus() != Tenant.Status.ACTIVE) {
			throw unavailable();
		}
		boolean enabled = settings.findById(tenant.getId()).map(TenantSettings::isPublicBookingEnabled).orElse(false);
		if (!enabled || subscriptions.findById(tenant.getId()).filter(s -> s.readOnly(Instant.now())).isPresent()) {
			throw unavailable();
		}
		return new PublicTenant(tenant.getId(), tenant.getName(), tenant.getSlug(), java.time.ZoneId.of(tenant.getTimezone()));
	}

	public Map<String, Object> profile(String slug) {
		PublicTenant t = resolve(slug);
		return TenantContext.runAs(t.id(), () -> tx.execute(status -> {
			List<ServiceOffering> active = services.findAllByActiveTrueOrderByNameAsc();
			int horizon = settings.findById(t.id()).orElseThrow().getBookingHorizonDays();
			return Map.of("name", t.name(), "slug", t.slug(), "timezone", t.timezone().getId(), "horizonDays", horizon,
					"services", active.stream().map(s -> Map.of("id", s.getId(), "name", s.getName(), "durationMinutes",
							s.getDurationMinutes())).toList());
		}));
	}

	public Map<String, Object> availableDates(String slug, UUID serviceId) {
		PublicTenant t = resolve(slug);
		return TenantContext.runAs(t.id(), () -> tx.execute(status -> {
			Instant now = Instant.now();
			appointments.expirePending(now, PendingRequests.TTL);
			ServiceOffering service = activeService(serviceId);
			var rules = agenda.forBot(t.id());
			var range = Availability.horizonRange(rules, now);
			List<String> dates = Availability.availableDays(rules, service.getDurationMinutes(), now,
					busy(range.from(), range.to()), rules.bookingHorizonDays()).stream().map(LocalDate::toString).toList();
			return Map.of("serviceId", serviceId, "timezone", rules.timezone().getId(), "dates", dates);
		}));
	}

	public Map<String, Object> availability(String slug, UUID serviceId, LocalDate date) {
		PublicTenant t = resolve(slug);
		return TenantContext.runAs(t.id(), () -> tx.execute(status -> {
			Instant now = Instant.now();
			appointments.expirePending(now, PendingRequests.TTL);
			ServiceOffering service = activeService(serviceId);
			var rules = agenda.forBot(t.id());
			var range = Availability.horizonRange(rules, now);
			Instant dayStart = Zones.toInstant(date, LocalTime.MIDNIGHT, rules.timezone());
			Instant dayEnd = Zones.toInstant(date.plusDays(1), LocalTime.MIDNIGHT, rules.timezone());
			List<Instant> slots = Availability.slotsForDay(rules, date, service.getDurationMinutes(), now,
					busy(dayStart, dayEnd)).stream().filter(s -> !s.isBefore(range.from()) && s.isBefore(range.to())).toList();
			return Map.of("serviceId", serviceId, "date", date.toString(), "timezone", rules.timezone().getId(), "slots",
					slots.stream().map(s -> Map.of("startsAt", Iso.format(s), "time", Zones.formatTime(s, rules.timezone())))
							.toList());
		}));
	}

	/**
	 * Cria um pedido pendente. Descartes silenciosos (campo isca, excesso de pendentes do telefone) respondem igual a
	 * sucesso; conflito de horário é 409.
	 */
	public Map<String, Boolean> request(String slug, PublicBookingRequest body, String ip) {
		limiter.consume("pub:ip:" + (ip == null ? "unknown" : ip), PublicLimits.REQUESTS_PER_IP);
		PublicTenant t = resolve(slug);
		limiter.consume("pub:tenant:" + t.id(), PublicLimits.REQUESTS_PER_TENANT);
		limiter.consume("pub:phone:" + t.id() + ":" + OpaqueToken.hash(body.phone()), PublicLimits.REQUESTS_PER_PHONE);
		if (body.website() != null && !body.website().isEmpty()) {
			return Map.of("ok", true);
		}

		Created created = TenantContext.runAs(t.id(), () -> {
			// Transação própria: um 400 ou 409 abaixo não pode desfazer a expiração.
			tx.executeWithoutResult(status -> appointments.expirePending(Instant.now(), PendingRequests.TTL));
			return tx.execute(status -> book(t, body));
		});
		if (created != null) {
			notify(t.id(), created);
		}
		return Map.of("ok", true);
	}

	private record Created(String patientEmail, String whenText) {
	}

	/** A agenda é única por empresa: trava a empresa para checar o conflito e gravar serem uma coisa só. */
	private Created book(PublicTenant t, PublicBookingRequest body) {
		tenants.lockById(t.id());
		ServiceOffering service = activeService(body.serviceId());
		var rules = agenda.forBot(t.id());
		Instant now = Instant.now();
		Instant startsAt = body.startsAt();
		Instant endsAt = startsAt.plusSeconds(service.getDurationMinutes() * 60L);
		var range = Availability.horizonRange(rules, now);
		boolean onGrid = Availability.slotsForDay(rules, Zones.localDate(startsAt, rules.timezone()),
				service.getDurationMinutes(), now, List.of()).contains(startsAt);
		if (!onGrid || startsAt.isBefore(range.from()) || !startsAt.isBefore(range.to())) {
			throw new AppException(ErrorCode.VALIDATION_FAILED, "Escolha um horário da lista de disponíveis",
					HttpStatus.BAD_REQUEST, new FieldErrors().add("startsAt", "Horário indisponível").details());
		}
		if (!busy(startsAt, endsAt).isEmpty()) {
			throw SlotConflicts.unavailable();
		}

		Contact contact = contacts.findByPhone(body.phone()).stream().findFirst()
				.orElseGet(() -> contacts.save(new Contact(body.name(), body.phone())));
		// Cadastro existente nunca é sobrescrito: só preenche o que está vazio.
		if (contact.getName() == null) {
			contact.setName(body.name());
		}
		if (contact.getEmail() == null) {
			contact.setEmail(body.email());
		}
		if (appointments.countByContactIdAndStatus(contact.getId(),
				AppointmentStatus.PENDING) >= PublicLimits.MAX_PENDING_PER_PHONE) {
			return null;
		}
		try {
			appointments.saveAndFlush(new Appointment(contact, service, AppointmentSource.PUBLIC_LINK, startsAt, endsAt,
					AppointmentStatus.PENDING, null, body.modality()));
		}
		catch (DataAccessException e) {
			throw SlotConflicts.isConflict(e) ? SlotConflicts.unavailable() : e;
		}
		return new Created(contact.getEmail(), MailTemplates.formatWhen(startsAt, rules.timezone()));
	}

	/** Avisos depois do commit: uma falha de e-mail nunca desfaz nem atrasa o pedido. */
	private void notify(UUID tenantId, Created created) {
		mail.send(MailTemplates.requestReceived(created.patientEmail(), created.whenText()));
		memberships.findEmailsByRole(tenantId, MembershipRole.ADMIN, PageRequest.ofSize(1)).stream().findFirst()
				.ifPresent(admin -> mail.send(
						MailTemplates.newRequest(admin, created.whenText(), webOrigin + "/painel/pedidos")));
	}

	private List<Availability.Busy> busy(Instant from, Instant to) {
		return appointments.findBusy(from, to, AppointmentStatus.INACTIVE).stream()
				.map(a -> new Availability.Busy(a.getScheduledAt(), a.getEndsAt())).toList();
	}

	private ServiceOffering activeService(UUID id) {
		return services.findById(id).filter(ServiceOffering::isActive).orElseThrow(() -> IdPath.notFound("Serviço"));
	}

	private static AppException unavailable() {
		return new AppException(ErrorCode.NOT_FOUND, "Esta agenda não está disponível", HttpStatus.NOT_FOUND, null);
	}
}
