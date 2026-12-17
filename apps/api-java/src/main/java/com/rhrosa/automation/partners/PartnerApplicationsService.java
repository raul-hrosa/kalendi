package com.rhrosa.automation.partners;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.common.ratelimit.RateLimit;
import com.rhrosa.automation.common.ratelimit.RateLimiter;
import com.rhrosa.automation.common.security.OpaqueToken;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.config.AppProperties;
import com.rhrosa.automation.demo.SeedProperties;
import com.rhrosa.automation.mail.MailDispatcher;
import com.rhrosa.automation.mail.MailTemplates;

/**
 * Pedidos de parceria da landing. A rota de entrada é pública, então tudo que chega é limitado (por origem, por
 * e-mail e no total) e nada volta para quem enviou: pedido repetido e pedido de robô respondem igual ao válido.
 * Quem recebe o aviso é só o operador; a candidata nunca recebe e-mail desta rota (seria uma forma de mandar
 * e-mail a terceiros).
 */
@Service
public class PartnerApplicationsService {

	private static final RateLimit PER_IP = new RateLimit(30, java.time.Duration.ofHours(1));
	private static final RateLimit PER_EMAIL = new RateLimit(3, java.time.Duration.ofHours(1));
	private static final RateLimit TOTAL = new RateLimit(100, java.time.Duration.ofHours(1));

	private final PartnerApplicationRepository applications;
	private final RateLimiter limiter;
	private final MailDispatcher mail;
	private final AuditService audit;
	private final PartnerProperties properties;
	private final SeedProperties seed;
	private final AppProperties app;

	PartnerApplicationsService(PartnerApplicationRepository applications, RateLimiter limiter, MailDispatcher mail,
			AuditService audit, PartnerProperties properties, SeedProperties seed, AppProperties app) {
		this.applications = applications;
		this.limiter = limiter;
		this.mail = mail;
		this.audit = audit;
		this.properties = properties;
		this.seed = seed;
		this.app = app;
	}

	/** Guarda o pedido e avisa o operador. Repetido (mesmo e-mail) e isca preenchida: descartados sem aviso. */
	public void submit(PartnerApplicationRequest body, String ip) {
		limiter.consume("partner:ip:" + (ip == null ? "unknown" : ip), PER_IP);
		limiter.consume("partner:email:" + OpaqueToken.hash(body.email()), PER_EMAIL);
		if (body.website() != null && !body.website().isEmpty()) {
			return;
		}
		if (applications.existsByEmailIgnoreCase(body.email())) {
			return;
		}
		limiter.consume("partner:total", TOTAL);
		PartnerApplication saved;
		try {
			saved = applications.saveAndFlush(new PartnerApplication(body.name(), body.email(), body.phone(), body.crp(),
					body.experience(), body.format(), body.challenge(), body.source()));
		}
		catch (DataIntegrityViolationException duplicate) {
			return; // duas chamadas ao mesmo tempo: a outra venceu
		}
		String to = recipient();
		if (to != null) {
			mail.send(MailTemplates.partnerApplication(to, saved.getName(), saved.getEmail(), saved.getPhone(),
					saved.getCrp(), saved.getExperience(), saved.getFormat(), saved.getChallenge(),
					app.webOrigin().toString().replaceAll("/+$", "") + "/platform/parceiros"));
		}
	}

	private String recipient() {
		return properties.notifyEmail() != null ? properties.notifyEmail() : seed.platformAdminEmail();
	}

	/** Os pedidos mais recentes (até 300), com a contagem por situação; {@code status} nulo traz todos. */
	@Transactional(readOnly = true)
	public Map<String, Object> list(PartnerStatus status) {
		List<PartnerApplication> rows = status == null ? applications.findTop300ByOrderByCreatedAtDesc()
				: applications.findTop300ByStatusOrderByCreatedAtDesc(status);
		Map<PartnerStatus, Long> counts = new EnumMap<>(PartnerStatus.class);
		for (PartnerStatus s : PartnerStatus.values()) {
			counts.put(s, 0L);
		}
		for (Object[] row : applications.countByStatus()) {
			counts.put((PartnerStatus) row[0], (Long) row[1]);
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("items", rows.stream().map(PartnerApplicationsService::view).toList());
		out.put("counts", counts);
		return out;
	}

	@Transactional
	public Map<String, Object> changeStatus(String id, PartnerStatus next, UUID actorId, String ip) {
		PartnerApplication row = applications.findById(IdPath.parse(id))
				.orElseThrow(() -> IdPath.notFound("Pedido de parceria"));
		PartnerStatus before = row.getStatus();
		if (before != next) {
			row.changeStatus(next);
			// só o identificador e as situações: nome, e-mail e telefone não vão para a trilha de auditoria
			audit.record(AuditEntry.of("partner_application.status_changed", actorId, null, ip).withMetadata(
					Map.of("applicationId", row.getId().toString(), "from", before.name(), "to", next.name())));
		}
		return view(row);
	}

	private static Map<String, Object> view(PartnerApplication p) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("id", p.getId());
		out.put("name", p.getName());
		out.put("email", p.getEmail());
		out.put("phone", p.getPhone());
		out.put("crp", p.getCrp());
		out.put("experience", p.getExperience());
		out.put("format", p.getFormat());
		out.put("challenge", p.getChallenge());
		out.put("source", p.getSource());
		out.put("status", p.getStatus());
		out.put("createdAt", Iso.format(p.getCreatedAt()));
		return out;
	}
}
