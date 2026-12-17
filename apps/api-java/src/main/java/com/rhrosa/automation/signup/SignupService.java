package com.rhrosa.automation.signup;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.AuthService;
import com.rhrosa.automation.auth.IssuedSession;
import com.rhrosa.automation.auth.Membership;
import com.rhrosa.automation.auth.MembershipRepository;
import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.auth.UserRepository;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.ratelimit.RateLimit;
import com.rhrosa.automation.common.ratelimit.RateLimiter;
import com.rhrosa.automation.common.security.OpaqueToken;
import com.rhrosa.automation.config.AppProperties;
import com.rhrosa.automation.mail.MailDispatcher;
import com.rhrosa.automation.mail.MailProperties;
import com.rhrosa.automation.mail.MailTemplates;
import com.rhrosa.automation.tenant.Slugs;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantProvisioner;
import com.rhrosa.automation.tenant.TenantRepository;

/** Cadastro self-service: usuário, empresa de psicólogo e vínculo ADMIN em uma transação. */
@Service
public class SignupService {

	/** Cadastros por IP (rota pública que cria conta e empresa): 5 por hora. */
	static final RateLimit SIGNUPS_PER_IP = new RateLimit(5, Duration.ofHours(1));
	static final int TRIAL_DAYS = 14;
	private static final int VERIFICATION_TTL_HOURS = 24;
	private static final int MAX_SLUG_ATTEMPTS = 20;
	private static final String FALLBACK_SLUG = "psicologo";

	private final UserRepository users;
	private final MembershipRepository memberships;
	private final TenantRepository tenants;
	private final EmailVerificationRepository verifications;
	private final TenantProvisioner provisioner;
	private final AuthService auth;
	private final AuditService audit;
	private final RateLimiter limiter;
	private final PasswordEncoder encoder;
	private final MailDispatcher mail;
	private final TransactionTemplate tx;
	private final String webOrigin;
	private final String welcomeCopyTo;

	SignupService(UserRepository users, MembershipRepository memberships, TenantRepository tenants,
			EmailVerificationRepository verifications, TenantProvisioner provisioner, AuthService auth,
			AuditService audit, RateLimiter limiter, PasswordEncoder encoder, MailDispatcher mail,
			PlatformTransactionManager txManager, AppProperties props, MailProperties mailProps) {
		this.users = users;
		this.memberships = memberships;
		this.tenants = tenants;
		this.verifications = verifications;
		this.provisioner = provisioner;
		this.auth = auth;
		this.audit = audit;
		this.limiter = limiter;
		this.encoder = encoder;
		this.mail = mail;
		this.tx = new TransactionTemplate(txManager);
		this.webOrigin = props.webOrigin().toString().replaceAll("/+$", "");
		this.welcomeCopyTo = mailProps.bcc();
	}

	public IssuedSession signup(SignupRequest body, String ip) {
		limiter.consume("signup:" + (ip == null ? "unknown" : ip), SIGNUPS_PER_IP);
		if (body.slug() != null && Slugs.reserved(body.slug())) {
			throw conflict("Este endereço não está disponível", "slug");
		}
		if (users.findByEmail(body.email()).isPresent()) {
			throw conflict("Já existe uma conta com este e-mail", "email");
		}

		String passwordHash = encoder.encode(body.password());
		String token = OpaqueToken.generate();
		Created created = create(body, passwordHash, token);

		audit.record(AuditEntry.of("auth.signup", created.userId(), created.tenantId(), ip));
		// O cadastro vale mesmo se o e-mail falhar: a pessoa já está dentro e pode pedir outro.
		mail.send(MailTemplates.emailVerification(body.email(), body.name(), webOrigin + "/verificar-email?token=" + token));
		return auth.startSession(created.userId(), created.tenantId());
	}

	private record Created(UUID userId, UUID tenantId) {
	}

	/** Cria tudo; sem {@code slug}, tenta o endereço derivado do nome e depois com sufixo numérico. */
	private Created create(SignupRequest body, String passwordHash, String token) {
		boolean explicit = body.slug() != null;
		String suggested = Slugs.suggest(body.name());
		String base = explicit ? body.slug() : (suggested.length() >= 3 ? suggested : FALLBACK_SLUG);
		for (int attempt = 1; attempt <= (explicit ? 1 : MAX_SLUG_ATTEMPTS); attempt++) {
			String suffix = attempt == 1 ? "" : "-" + attempt;
			String slug = trimSlug(base, 40 - suffix.length()) + suffix;
			if (Slugs.reserved(slug)) {
				continue;
			}
			if (tenants.existsBySlug(slug)) {
				if (explicit) {
					throw conflict("Este endereço não está disponível", "slug");
				}
				continue;
			}
			try {
				return tx.execute(status -> persist(body, passwordHash, token, slug));
			} catch (DataIntegrityViolationException e) {
				// Corrida: alguém tomou o e-mail ou o endereço entre a checagem e a gravação.
				if (users.findByEmail(body.email()).isPresent()) {
					throw conflict("Já existe uma conta com este e-mail", "email");
				}
				if (explicit) {
					throw conflict("Este endereço não está disponível", "slug");
				}
			}
		}
		throw conflict("Não foi possível reservar um endereço. Informe outro.", "slug");
	}

	private Created persist(SignupRequest body, String passwordHash, String token, String slug) {
		Instant now = Instant.now();
		User user = users.save(new User(body.name(), body.email(), passwordHash));
		UUID tenantId = provisioner.provision(body.name(), slug, Tenant.BusinessType.PSYCHOLOGIST);
		Tenant tenant = tenants.findById(tenantId).orElseThrow();
		memberships.save(new Membership(user, tenant, MembershipRole.ADMIN));
		provisioner.startTrial(tenantId, now.plus(TRIAL_DAYS, ChronoUnit.DAYS));
		verifications.save(new EmailVerification(user.getId(), OpaqueToken.hash(token),
				now.plus(VERIFICATION_TTL_HOURS, ChronoUnit.HOURS)));
		return new Created(user.getId(), tenantId);
	}

	/** Confirma o e-mail pelo token do link (uso único, 24 h). */
	public Map<String, Boolean> verifyEmail(String token) {
		if (!OpaqueToken.wellFormed(token)) {
			throw invalidLink();
		}
		EmailVerification row = verifications.findByTokenHash(OpaqueToken.hash(token)).orElseThrow(SignupService::invalidLink);
		if (row.getUsedAt() != null) {
			throw used();
		}
		if (!row.getExpiresAt().isAfter(Instant.now())) {
			throw new AppException(ErrorCode.INVITE_EXPIRED, "Este link venceu. Entre no painel para receber outro.",
					HttpStatus.GONE, null);
		}
		tx.executeWithoutResult(status -> {
			Instant now = Instant.now();
			if (verifications.claim(row.getId(), now) != 1) {
				throw used();
			}
			users.markEmailVerified(row.getUserId(), now);
		});
		// Só chega aqui quem ganhou o claim: o link vale uma vez, então o boas-vindas sai uma vez. Cópia oculta só neste e-mail.
		users.findById(row.getUserId()).ifPresent(user -> mail
				.send(MailTemplates.welcome(user.getEmail(), user.getName(), webOrigin + "/painel").withBcc(welcomeCopyTo)));
		return Map.of("ok", true);
	}

	private static String trimSlug(String base, int max) {
		String cut = base.length() > max ? base.substring(0, max) : base;
		return cut.replaceAll("-+$", "");
	}

	private static AppException conflict(String message, String path) {
		return new AppException(ErrorCode.CONFLICT, message, HttpStatus.CONFLICT,
				List.of(Map.of("path", path, "message", message)));
	}

	private static AppException invalidLink() {
		return new AppException(ErrorCode.NOT_FOUND, "Link inválido. Confira se copiou o endereço inteiro.",
				HttpStatus.NOT_FOUND, null);
	}

	private static AppException used() {
		return new AppException(ErrorCode.INVITE_USED, "Este link já foi usado.", HttpStatus.GONE, null);
	}
}
