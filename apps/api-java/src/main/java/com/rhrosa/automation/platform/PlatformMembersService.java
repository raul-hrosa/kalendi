package com.rhrosa.automation.platform;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.MemberRow;
import com.rhrosa.automation.auth.Membership;
import com.rhrosa.automation.auth.MembershipId;
import com.rhrosa.automation.auth.MembershipRepository;
import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.auth.UserRepository;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.invites.InviteLink;
import com.rhrosa.automation.invites.InviteRow;
import com.rhrosa.automation.invites.InvitePurpose;
import com.rhrosa.automation.invites.InvitesService;
import com.rhrosa.automation.tenant.TenantRepository;

/** Usuários e convites de uma empresa no console (spec 16.3, aba Usuários). Toda escrita vai para a auditoria. */
@Service
class PlatformMembersService {

	private static final int INVITES_SHOWN = 50;

	private final TenantRepository tenants;
	private final MembershipRepository memberships;
	private final UserRepository users;
	private final InvitesService invites;
	private final AuditService audit;

	PlatformMembersService(TenantRepository tenants, MembershipRepository memberships, UserRepository users,
			InvitesService invites, AuditService audit) {
		this.tenants = tenants;
		this.memberships = memberships;
		this.users = users;
		this.invites = invites;
		this.audit = audit;
	}

	private void ensureTenant(UUID tenantId) {
		if (!tenants.existsById(tenantId)) {
			throw IdPath.notFound("Empresa");
		}
	}

	Map<String, Object> list(UUID tenantId) {
		ensureTenant(tenantId);
		Instant now = Instant.now();
		List<Map<String, Object>> members = memberships.findMembers(tenantId).stream().map(PlatformMembersService::member).toList();
		List<Map<String, Object>> rows = invites.rows(tenantId, INVITES_SHOWN).stream()
				.map(i -> invite(i, now)).sorted(Comparator.comparingInt(i -> ((Status) i.get("status")).ordinal())).toList();
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("members", members);
		out.put("invites", rows);
		return out;
	}

	/** Pendentes primeiro, depois usados, depois vencidos; dentro de cada grupo, os mais novos antes. */
	private enum Status { PENDING, USED, EXPIRED }

	private static Map<String, Object> member(MemberRow m) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("userId", m.userId());
		out.put("name", m.name());
		out.put("email", m.email());
		out.put("role", m.role());
		out.put("active", m.active());
		out.put("lastLoginAt", m.lastLoginAt() == null ? null : Iso.format(m.lastLoginAt()));
		out.put("createdAt", Iso.format(m.createdAt()));
		return out;
	}

	private static Map<String, Object> invite(InviteRow i, Instant now) {
		Status status = i.usedAt() != null ? Status.USED : !i.expiresAt().isAfter(now) ? Status.EXPIRED : Status.PENDING;
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("id", i.id());
		out.put("email", i.email());
		out.put("role", i.role());
		out.put("purpose", i.purpose());
		out.put("status", status);
		out.put("expiresAt", Iso.format(i.expiresAt()));
		out.put("usedAt", i.usedAt() == null ? null : Iso.format(i.usedAt()));
		out.put("createdAt", Iso.format(i.createdAt()));
		out.put("createdBy", i.createdById() == null ? null : Map.of("id", i.createdById(), "name", i.createdByName()));
		return out;
	}

	InviteLink invite(UUID tenantId, String email, MembershipRole role, Actor actor) {
		ensureTenant(tenantId);
		if (memberships.hasMemberWithEmail(tenantId, email)) {
			throw new AppException(ErrorCode.CONFLICT, "Este e-mail já tem acesso a esta empresa", HttpStatus.CONFLICT,
					List.of(Map.of("path", "email", "message", "Já tem acesso")));
		}
		InviteLink link = invites.create(tenantId, email, role, InvitePurpose.INVITE, actor.userId());
		invites.sendInvitation(tenantId, link);
		audit.record(AuditEntry.of("user.invited", actor.userId(), tenantId, actor.ip())
				.withMetadata(Map.of("email", email, "role", role.name(), "inviteId", link.id().toString())));
		return link;
	}

	/** Revoga um link pendente: ele vence na hora. Link já usado ou vencido não muda nada nem vai para a auditoria. */
	void revokeInvite(UUID tenantId, UUID inviteId, Actor actor) {
		invites.revoke(tenantId, inviteId).ifPresent(invite -> audit.record(
				AuditEntry.of("invite.revoked", actor.userId(), tenantId, actor.ip()).withMetadata(Map.of("inviteId",
						inviteId.toString(), "email", invite.getEmail(), "purpose", invite.getPurpose().name()))));
	}

	@Transactional
	void remove(UUID tenantId, UUID userId, Actor actor) {
		Membership membership = memberships.findById(new MembershipId(userId, tenantId))
				.orElseThrow(() -> IdPath.notFound("Vínculo"));
		String email = users.findById(userId).orElseThrow().getEmail();
		memberships.delete(membership);
		audit.record(AuditEntry.of("membership.removed", actor.userId(), tenantId, actor.ip())
				.withMetadata(Map.of("userId", userId.toString(), "email", email, "role", membership.getRole().name())));
	}

	/** Link de redefinição de senha (1 hora) para um usuário com vínculo nesta empresa. */
	InviteLink passwordReset(UUID tenantId, UUID userId, Actor actor) {
		Membership membership = memberships.findById(new MembershipId(userId, tenantId))
				.orElseThrow(() -> IdPath.notFound("Vínculo"));
		String email = users.findById(userId).orElseThrow().getEmail();
		InviteLink link = invites.create(tenantId, email, membership.getRole(), InvitePurpose.PASSWORD_RESET,
				actor.userId());
		audit.record(AuditEntry.of("user.password_reset_requested", actor.userId(), tenantId, actor.ip())
				.withMetadata(Map.of("userId", userId.toString(), "email", email, "inviteId", link.id().toString())));
		return link;
	}
}
