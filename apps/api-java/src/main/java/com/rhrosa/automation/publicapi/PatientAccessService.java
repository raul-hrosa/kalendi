package com.rhrosa.automation.publicapi;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.appointments.Appointment;
import com.rhrosa.automation.appointments.AppointmentModality;
import com.rhrosa.automation.appointments.AppointmentRepository;
import com.rhrosa.automation.appointments.AppointmentStatus;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.ratelimit.RateLimiter;
import com.rhrosa.automation.common.security.OpaqueToken;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.config.AppProperties;
import com.rhrosa.automation.contacts.ContactRepository;
import com.rhrosa.automation.mail.MailDispatcher;
import com.rhrosa.automation.mail.MailTemplates;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;

/** Área do paciente: link por e-mail (uso único, 15 min) e leitura das próximas sessões. */
@Service
class PatientAccessService {

	static final Duration TOKEN_TTL = Duration.ofMinutes(15);
	private static final int UPCOMING_LIMIT = 10;

	private final PublicBookingService booking;
	private final PatientAccessLinkRepository links;
	private final ContactRepository contacts;
	private final AppointmentRepository appointments;
	private final TenantRepository tenants;
	private final RateLimiter limiter;
	private final MailDispatcher mail;
	private final TransactionTemplate tx;
	private final String webOrigin;

	PatientAccessService(PublicBookingService booking, PatientAccessLinkRepository links, ContactRepository contacts,
			AppointmentRepository appointments, TenantRepository tenants, RateLimiter limiter, MailDispatcher mail,
			TransactionTemplate tx, AppProperties props) {
		this.booking = booking;
		this.links = links;
		this.contacts = contacts;
		this.appointments = appointments;
		this.tenants = tenants;
		this.limiter = limiter;
		this.mail = mail;
		this.tx = tx;
		this.webOrigin = props.webOrigin().toString().replaceAll("/+$", "");
	}

	/** Resposta sempre igual: só quem tem cadastro com esse e-mail recebe o link, e isso corre depois da resposta. */
	Map<String, Boolean> requestLink(String slug, String email, String ip) {
		limiter.consume("pub:access-ip:" + (ip == null ? "unknown" : ip), PublicLimits.ACCESS_PER_IP);
		PublicTenant tenant = booking.resolve(slug);
		limiter.consume("pub:access:" + tenant.id() + ":" + OpaqueToken.hash(email), PublicLimits.ACCESS_PER_EMAIL);
		mail.runAsync("link do paciente", () -> issue(tenant, email));
		return Map.of("ok", true);
	}

	private void issue(PublicTenant tenant, String email) {
		boolean known = TenantContext.runAs(tenant.id(), () -> contacts.existsByEmailIgnoreCase(email));
		if (!known) {
			return;
		}
		String token = OpaqueToken.generate();
		links.save(new PatientAccessLink(tenant.id(), email, OpaqueToken.hash(token), Instant.now().plus(TOKEN_TTL)));
		mail.send(MailTemplates.patientAccess(email, webOrigin + "/agenda/" + tenant.slug() + "/acesso?token=" + token));
	}

	record Exchanged(PatientClaims claims, String slug) {
	}

	/** Troca o token (uso único) pelas claims da sessão do paciente. */
	Exchanged exchange(String token) {
		PatientAccessLink row = links.findByTokenHash(OpaqueToken.hash(token))
				.orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Link inválido. Peça um novo.",
						HttpStatus.NOT_FOUND, null));
		if (row.getUsedAt() != null) {
			throw used();
		}
		if (!row.getExpiresAt().isAfter(Instant.now())) {
			throw new AppException(ErrorCode.INVITE_EXPIRED, "Este link venceu. Peça um novo.", HttpStatus.GONE, null);
		}
		tx.executeWithoutResult(status -> {
			if (links.claim(row.getId(), Instant.now()) != 1) {
				throw used();
			}
		});
		String slug = tenants.findById(row.getTenantId()).map(Tenant::getSlug).orElseThrow();
		return new Exchanged(new PatientClaims(row.getTenantId(), row.getEmail()), slug);
	}

	/** Próximas sessões do paciente com este psicólogo: só leitura. */
	Map<String, Object> sessions(PatientClaims claims) {
		Tenant tenant = tenants.findById(claims.tenantId()).filter(t -> t.getStatus() == Tenant.Status.ACTIVE)
				.orElseThrow(PatientAccessService::signInAgain);
		List<Map<String, Object>> upcoming = TenantContext.runAs(tenant.getId(), () -> tx.execute(status -> appointments
				.findUpcomingByEmail(claims.email(), Instant.now(), List.of(AppointmentStatus.PENDING, AppointmentStatus.CONFIRMED),
						PageRequest.ofSize(UPCOMING_LIMIT))
				.stream().map(PatientAccessService::view).toList()));
		return Map.of("psychologist", Map.of("name", tenant.getName(), "slug", tenant.getSlug()), "timezone",
				tenant.getTimezone(), "upcoming", upcoming);
	}

	private static Map<String, Object> view(Appointment a) {
		boolean showMeet = a.getStatus() == AppointmentStatus.CONFIRMED && a.getModality() == AppointmentModality.ONLINE;
		Map<String, Object> m = new java.util.LinkedHashMap<>();
		m.put("id", a.getId());
		m.put("startsAt", Iso.format(a.getScheduledAt()));
		m.put("endsAt", Iso.format(a.getEndsAt()));
		m.put("modality", a.getModality());
		m.put("status", a.getStatus());
		m.put("meetUrl", showMeet ? a.getMeetUrl() : null);
		m.put("recurring", a.getSeriesId() != null);
		return m;
	}

	static AppException signInAgain() {
		return new AppException(ErrorCode.UNAUTHORIZED, "Peça um novo link de acesso.", HttpStatus.UNAUTHORIZED, null);
	}

	private static AppException used() {
		return new AppException(ErrorCode.INVITE_USED, "Este link já foi usado.", HttpStatus.GONE, null);
	}
}
