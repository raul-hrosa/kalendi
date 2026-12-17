package com.rhrosa.automation.auth;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.SessionResponse.MembershipDto;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.ratelimit.RateLimit;
import com.rhrosa.automation.common.ratelimit.RateLimiter;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;

/** Login, troca de empresa e montagem da sessão (spec 7.1). */
@Service
public class AuthService {

	private static final Logger log = LoggerFactory.getLogger(AuthService.class);

	/** Todas as tentativas por IP, e só as que falham por e-mail+IP, a cada 15 minutos. */
	static final RateLimit LOGIN_PER_IP = new RateLimit(10, Duration.ofMinutes(15));
	static final RateLimit LOGIN_PER_EMAIL_IP = new RateLimit(5, Duration.ofMinutes(15));
	/** No máximo um registro de auditoria de bloqueio por janela. */
	private static final RateLimit THROTTLE_AUDIT = new RateLimit(1, Duration.ofMinutes(15));

	static final String INVALID_CREDENTIALS = "E-mail ou senha inválidos";
	private static final String SUSPENDED = "Esta empresa está suspensa. Fale com a RHROSA.";

	private final UserRepository users;
	private final MembershipRepository memberships;
	private final TenantRepository tenants;
	private final TokenService tokens;
	private final AuditService audit;
	private final RateLimiter limiter;
	private final PasswordEncoder encoder;
	/** Hash usado quando o e-mail não existe, para o tempo de resposta não revelar isso. */
	private volatile String dummyHash;

	AuthService(UserRepository users, MembershipRepository memberships, TenantRepository tenants,
			TokenService tokens, AuditService audit, RateLimiter limiter, PasswordEncoder encoder) {
		this.users = users;
		this.memberships = memberships;
		this.tenants = tenants;
		this.tokens = tokens;
		this.audit = audit;
		this.limiter = limiter;
		this.encoder = encoder;
	}

	/** Sem transação própria: o contador de tentativas precisa sobreviver à exceção de credenciais. */
	public IssuedSession login(String email, String password, String ip) {
		String ipKey = ip == null ? "desconhecido" : ip;
		throttle(email, ipKey, ip);

		Optional<User> found = users.findByEmail(email);
		boolean valid = passwordMatches(found.map(User::getPasswordHash).orElse(null), password);
		if (found.isEmpty() || !valid) {
			limiter.consume(emailKey(email, ipKey), LOGIN_PER_EMAIL_IP);
			log.warn("Tentativa de login recusada (ip={})", ip);
			throw new AppException(ErrorCode.UNAUTHORIZED, INVALID_CREDENTIALS, HttpStatus.UNAUTHORIZED, null);
		}
		User user = found.get();

		List<Membership> all = memberships.findAllByUser(user.getId());
		if (all.isEmpty() && !user.isPlatformAdmin()) {
			throw new AppException(ErrorCode.FORBIDDEN, "Seu usuário não tem acesso a nenhuma empresa",
					HttpStatus.FORBIDDEN, null);
		}
		// Com um único vínculo, já entra na empresa. Com vários, o frontend mostra a escolha.
		UUID activeTenant = null;
		if (all.size() == 1) {
			Tenant only = all.get(0).getTenant();
			if (only.getStatus() == Tenant.Status.ACTIVE) {
				activeTenant = only.getId();
			} else if (!user.isPlatformAdmin()) {
				throw suspended();
			}
		}
		users.touchLogin(user.getId(), Instant.now());
		audit.record(AuditEntry.of("auth.login", user.getId(), activeTenant, ip));
		return issue(user.getId(), activeTenant);
	}

	public IssuedSession switchTenant(UUID userId, UUID tenantId, UUID fromTenantId, String ip) {
		Membership membership = memberships.findByUserAndTenant(userId, tenantId)
				.orElseThrow(() -> new AppException(ErrorCode.FORBIDDEN, "Você não tem acesso a esta empresa",
						HttpStatus.FORBIDDEN, null));
		if (membership.getTenant().getStatus() != Tenant.Status.ACTIVE) {
			throw suspended();
		}
		Map<String, Object> meta = new java.util.HashMap<>();
		meta.put("fromTenantId", fromTenantId == null ? null : fromTenantId.toString());
		audit.record(AuditEntry.of("auth.tenant_switched", userId, tenantId, ip).withMetadata(meta));
		return issue(userId, tenantId);
	}

	/** Sessão atual, sem emitir token novo (/auth/me). */
	public SessionResponse session(UUID userId, UUID tenantId, Instant expiresAt, AuthInfo.SupportInfo support) {
		User user = users.findById(userId).orElseThrow();
		List<MembershipDto> list = memberships.findAllByUser(userId).stream().map(MembershipDto::of).toList();
		MembershipDto active = list.stream().filter(m -> m.tenantId().equals(tenantId)).findFirst().orElse(null);
		if (support != null && tenantId != null) {
			// Em suporte, o operador não tem vínculo: a empresa ativa vem do token (spec 16.4).
			Tenant tenant = tenants.findById(tenantId).orElseThrow();
			active = new MembershipDto(tenant.getId(), tenant.getName(), tenant.getSlug(), tenant.getBusinessType(),
					tenant.getStatus(), MembershipRole.ADMIN);
		}
		String expires = SessionResponse.iso(expiresAt);
		return new SessionResponse(
				new SessionResponse.SessionUser(user.getId(), user.getName(), user.getEmail(), user.getPlatformRole()),
				active, list, expires,
				support != null && tenantId != null
						? new SessionResponse.SupportSession(tenantId, support.reason(), expires) : null);
	}

	/** Abre o painel da empresa em modo suporte (spec 16.4): token de 60 minutos, motivo na auditoria. */
	public IssuedSession startSupport(UUID operatorId, UUID tenantId, String reason, String ip) {
		Tenant tenant = tenants.findById(tenantId).orElseThrow(
				() -> new AppException(ErrorCode.NOT_FOUND, "Empresa não encontrada", HttpStatus.NOT_FOUND, null));
		if (tenant.getStatus() != Tenant.Status.ACTIVE) {
			throw new AppException(ErrorCode.TENANT_SUSPENDED, "Só é possível abrir o painel de empresas ativas",
					HttpStatus.FORBIDDEN, null);
		}
		TokenService.Issued issued = tokens.signSupport(operatorId, tenantId, reason);
		audit.record(AuditEntry.of("support.session_started", operatorId, tenantId, ip)
				.withMetadata(Map.of("reason", reason, "expiresAt", SessionResponse.iso(issued.expiresAt())))
				.viaSupport());
		return new IssuedSession(session(operatorId, tenantId, issued.expiresAt(), new AuthInfo.SupportInfo(reason)),
				issued.token(), issued.expiresAt());
	}

	/** Sai do modo suporte: volta a uma sessão normal do operador, sem empresa. */
	public IssuedSession endSupport(UUID operatorId, UUID tenantId, String ip) {
		audit.record(AuditEntry.of("support.session_ended", operatorId, tenantId, ip).viaSupport());
		return issue(operatorId, null);
	}

	/** Invalida todos os tokens já emitidos para o usuário (sair, redefinir a senha). */
	public void revokeSessions(UUID userId) {
		users.revokeSessions(userId, Instant.now());
	}

	/** Sair: token ausente ou inválido não faz nada. */
	public void logout(String token) {
		Optional<PanelClaims> claims = token == null ? Optional.empty() : tokens.verify(token);
		if (claims.isEmpty()) {
			return;
		}
		PanelClaims c = claims.get();
		revokeSessions(c.userId());
		audit.record(AuditEntry.of("auth.logout", c.userId(), c.tenantId(), null));
	}

	/** Abre a sessão de quem acabou de se cadastrar (sem passar pela tela de login). */
	public IssuedSession startSession(UUID userId, UUID tenantId) {
		return issue(userId, tenantId);
	}

	private IssuedSession issue(UUID userId, UUID tenantId) {
		TokenService.Issued issued = tokens.sign(userId, tenantId);
		return new IssuedSession(session(userId, tenantId, issued.expiresAt(), null), issued.token(),
				issued.expiresAt());
	}

	/** Conta a tentativa no IP e barra quem já errou demais; registra o bloqueio uma vez por janela. */
	private void throttle(String email, String ipKey, String ip) {
		try {
			limiter.consume("login:ip:" + ipKey, LOGIN_PER_IP);
			limiter.assertBelow(emailKey(email, ipKey), LOGIN_PER_EMAIL_IP);
		} catch (AppException e) {
			if (e.code() == ErrorCode.RATE_LIMITED) {
				auditThrottle(email, ipKey, ip);
			}
			throw e;
		}
	}

	private void auditThrottle(String email, String ipKey, String ip) {
		try {
			limiter.consume("login:audited:" + ipKey + "|" + email, THROTTLE_AUDIT);
		} catch (AppException alreadyAudited) {
			return;
		}
		log.warn("Limite de tentativas de login atingido (ip={})", ip);
		// A auditoria exige um autor: só entra quando o e-mail é de uma conta (o alvo do ataque).
		users.findByEmail(email).ifPresent(target -> audit.record(AuditEntry
				.of("auth.login_throttled", target.getId(), null, ip)
				.withMetadata(Map.of("ipHash", sha256(ipKey), "emailHash", sha256(email)))));
	}

	private boolean passwordMatches(String hash, String password) {
		String against = hash != null ? hash : dummyHash();
		boolean matches = encoder.matches(password, against);
		return hash != null && matches;
	}

	private String dummyHash() {
		String hash = dummyHash;
		if (hash == null) {
			hash = encoder.encode("senha-inexistente");
			dummyHash = hash;
		}
		return hash;
	}

	private static String emailKey(String email, String ipKey) {
		return "login:email:" + email + ":" + ipKey;
	}

	private static AppException suspended() {
		return new AppException(ErrorCode.TENANT_SUSPENDED, SUSPENDED, HttpStatus.FORBIDDEN, null);
	}

	static String sha256(String value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
