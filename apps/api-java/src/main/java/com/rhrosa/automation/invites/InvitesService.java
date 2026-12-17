package com.rhrosa.automation.invites;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.Membership;
import com.rhrosa.automation.auth.MembershipRepository;
import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.auth.UserRepository;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.security.OpaqueToken;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.config.AppProperties;
import com.rhrosa.automation.mail.MailDispatcher;
import com.rhrosa.automation.mail.MailProperties;
import com.rhrosa.automation.mail.MailTemplates;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;

/**
 * Convites e links de redefinição de senha (spec 3.3 e 7.1). Quem gera é o console ou a recuperação de senha; o
 * aceite é público, pelo token, e de uso único.
 */
@Service
public class InvitesService {

	private static final int INVITE_TTL_HOURS = 7 * 24;
	private static final int PASSWORD_RESET_TTL_HOURS = 1;

	private final InviteRepository invites;
	private final UserRepository users;
	private final MembershipRepository memberships;
	private final TenantRepository tenants;
	private final AuditService audit;
	private final PasswordEncoder encoder;
	private final TransactionTemplate tx;
	private final String webOrigin;
	private final MailDispatcher mail;
	private final String welcomeCopyTo;

	InvitesService(InviteRepository invites, UserRepository users, MembershipRepository memberships,
			TenantRepository tenants, AuditService audit, PasswordEncoder encoder, PlatformTransactionManager txManager,
			AppProperties props, MailDispatcher mail, MailProperties mailProps) {
		this.invites = invites;
		this.users = users;
		this.memberships = memberships;
		this.tenants = tenants;
		this.audit = audit;
		this.encoder = encoder;
		this.tx = new TransactionTemplate(txManager);
		this.webOrigin = props.webOrigin().toString().replaceAll("/+$", "");
		this.mail = mail;
		this.welcomeCopyTo = mailProps.bcc();
	}

	/** Gera um link novo; os pendentes do mesmo e-mail, empresa e propósito vencem na hora. */
	public InviteLink create(UUID tenantId, String email, MembershipRole role, InvitePurpose purpose, UUID createdBy) {
		String token = OpaqueToken.generate();
		Instant now = Instant.now();
		int hours = purpose == InvitePurpose.INVITE ? INVITE_TTL_HOURS : PASSWORD_RESET_TTL_HOURS;
		Invite invite = tx.execute(status -> {
			invites.expirePending(tenantId, email, purpose, now);
			return invites.save(new Invite(tenantId, email, role, purpose, OpaqueToken.hash(token),
					now.plus(hours, ChronoUnit.HOURS), createdBy));
		});
		return new InviteLink(invite.getId(), email, role, purpose, invite.getExpiresAt(), token,
				webOrigin + "/convite/" + token);
	}

	/** Envia o convite por e-mail (fora da requisição); o link na tela do console continua valendo como reserva. */
	public void sendInvitation(UUID tenantId, InviteLink link) {
		String tenantName = tenants.findById(tenantId).map(t -> t.getName()).orElse("sua empresa");
		String name = users.findByEmail(link.email()).map(u -> u.getName()).orElse(null);
		mail.send(MailTemplates.invitation(link.email(), name, tenantName, link.url()));
	}

	/** Endereço completo no site (origem do front + caminho). */
	public String webUrl(String path) {
		return webOrigin + path;
	}

	/** Quantos convites e links de redefinição da empresa ainda valem. */
	public long pendingCount(UUID tenantId) {
		return invites.countPending(tenantId, Instant.now());
	}

	/** Os últimos {@code limit} convites da empresa, mais novos primeiro. */
	public List<InviteRow> rows(UUID tenantId, int limit) {
		return invites.findRows(tenantId, PageRequest.of(0, limit));
	}

	/**
	 * Revoga um link pendente da empresa, que vence na hora, e o devolve. Vazio se já estava usado ou vencido. O
	 * convite de outra empresa é "não encontrado": a tabela é global, então a empresa é conferida aqui.
	 */
	public Optional<Invite> revoke(UUID tenantId, UUID inviteId) {
		Invite invite = invites.findById(inviteId).filter(i -> i.getTenantId().equals(tenantId))
				.orElseThrow(() -> IdPath.notFound("Convite"));
		Integer changed = tx.execute(status -> invites.expire(inviteId, Instant.now()));
		return changed != null && changed > 0 ? Optional.of(invite) : Optional.empty();
	}

	/** Dados públicos, se o link ainda vale. */
	public PublicInvite describe(String token) {
		Usable usable = usable(token);
		Invite invite = usable.invite();
		Optional<User> user = users.findByEmail(invite.getEmail());
		boolean hasAccount = user.map(u -> u.getPasswordHash() != null).orElse(false);
		return new PublicInvite(invite.getPurpose(), invite.getEmail(), invite.getRole(),
				new PublicInvite.TenantInfo(usable.tenant().getName(), usable.tenant().getBusinessType()), hasAccount,
				user.map(User::getName).orElse(null), invite.getExpiresAt().toString());
	}

	/**
	 * Convite: cria o usuário (ou confirma a senha de quem já tem conta) e o vínculo. Redefinição: grava a senha nova
	 * e derruba as sessões abertas. O link é marcado como usado na mesma transação, com condição, então dois aceites
	 * simultâneos não passam.
	 */
	public AcceptInviteResponse accept(String token, AcceptInviteRequest body, String ip) {
		Usable usable = usable(token);
		Invite invite = usable.invite();
		Optional<User> existing = users.findByEmail(invite.getEmail());
		boolean hasPassword = existing.map(u -> u.getPasswordHash() != null).orElse(false);

		if (invite.getPurpose() == InvitePurpose.PASSWORD_RESET && existing.isEmpty()) {
			throw invalid();
		}
		if (invite.getPurpose() == InvitePurpose.INVITE && hasPassword
				&& !encoder.matches(body.password(), existing.get().getPasswordHash())) {
			throw new AppException(ErrorCode.UNAUTHORIZED,
					"Você já tem conta na RHROSA. Informe a sua senha atual para aceitar o convite.",
					HttpStatus.UNAUTHORIZED, null);
		}
		if (invite.getPurpose() == InvitePurpose.INVITE && !hasPassword && body.name() == null
				&& existing.map(User::getName).isEmpty()) {
			throw new FieldErrors().add("name", "Informe seu nome").throwNow();
		}

		boolean needsNewPassword = invite.getPurpose() == InvitePurpose.PASSWORD_RESET || !hasPassword;
		String passwordHash = needsNewPassword ? encoder.encode(body.password()) : null;

		UUID userId;
		try {
			userId = tx.execute(status -> apply(invite, body, existing, passwordHash));
		} catch (DataIntegrityViolationException e) {
			// Dois convites para o mesmo e-mail novo aceitos juntos: o segundo perde a corrida pelo cadastro.
			throw new AppException(ErrorCode.CONFLICT, "Já existe uma conta com este e-mail", HttpStatus.CONFLICT, null);
		}

		audit.record(AuditEntry
				.of(invite.getPurpose() == InvitePurpose.INVITE ? "invite.accepted" : "user.password_reset", userId,
						invite.getTenantId(), ip)
				.withMetadata(Map.of("inviteId", invite.getId().toString(), "role", invite.getRole().name())));
		// Quem define a primeira senha ativa a conta agora: é o mesmo boas-vindas de quem se cadastra sozinho (com a cópia
		// oculta). Conta que já tinha senha, entrando em outra empresa, e redefinição de senha não recebem.
		if (invite.getPurpose() == InvitePurpose.INVITE && !hasPassword) {
			users.findById(userId).ifPresent(user -> mail
					.send(MailTemplates.welcome(user.getEmail(), user.getName(), webOrigin + "/painel").withBcc(welcomeCopyTo)));
		}
		return new AcceptInviteResponse(true, invite.getEmail(), invite.getPurpose());
	}

	private UUID apply(Invite invite, AcceptInviteRequest body, Optional<User> existing, String passwordHash) {
		Instant now = Instant.now();
		if (invites.claim(invite.getId(), now) != 1) {
			throw used();
		}
		boolean hadPassword = existing.map(u -> u.getPasswordHash() != null).orElse(false);
		User user;
		if (existing.isEmpty()) {
			user = users.save(new User(body.name(), invite.getEmail(), passwordHash));
		} else {
			user = existing.get();
			if (passwordHash != null) {
				user.changePassword(passwordHash);
				if (body.name() != null && !hadPassword) {
					user.rename(body.name());
				}
				users.save(user);
			}
		}
		if (invite.getPurpose() == InvitePurpose.INVITE) {
			Tenant tenant = tenants.findById(invite.getTenantId()).orElseThrow();
			Optional<Membership> link = memberships.findByUserAndTenant(user.getId(), tenant.getId());
			if (link.isPresent()) {
				link.get().changeRole(invite.getRole());
			} else {
				memberships.save(new Membership(user, tenant, invite.getRole()));
			}
		} else {
			// Redefinir a senha derruba as sessões abertas com a senha antiga.
			users.revokeSessions(user.getId(), now);
		}
		return user.getId();
	}

	private record Usable(Invite invite, Tenant tenant) {
	}

	private Usable usable(String token) {
		if (!OpaqueToken.wellFormed(token)) {
			throw invalid();
		}
		Invite invite = invites.findByTokenHash(OpaqueToken.hash(token)).orElseThrow(InvitesService::invalid);
		Tenant tenant = tenants.findById(invite.getTenantId()).orElseThrow(InvitesService::invalid);
		if (tenant.getStatus() == Tenant.Status.ARCHIVED) {
			throw invalid();
		}
		if (invite.getUsedAt() != null) {
			throw new AppException(ErrorCode.INVITE_USED, "Este link já foi usado. Entre com seu e-mail e senha.",
					HttpStatus.GONE, null);
		}
		if (!invite.getExpiresAt().isAfter(Instant.now())) {
			throw new AppException(ErrorCode.INVITE_EXPIRED, "Este link venceu. Peça um novo à RHROSA.", HttpStatus.GONE,
					null);
		}
		return new Usable(invite, tenant);
	}

	private static AppException invalid() {
		return new AppException(ErrorCode.NOT_FOUND,
				"Link inválido. Confira se copiou o endereço inteiro ou peça um novo à RHROSA.", HttpStatus.NOT_FOUND,
				null);
	}

	private static AppException used() {
		return new AppException(ErrorCode.INVITE_USED, "Este link já foi usado.", HttpStatus.GONE, null);
	}
}
