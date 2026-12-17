package com.rhrosa.automation.platform;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.auth.UserRepository;
import com.rhrosa.automation.invites.InviteLink;
import com.rhrosa.automation.invites.InvitePurpose;
import com.rhrosa.automation.invites.InvitesService;
import com.rhrosa.automation.tenant.TenantProvisioner;

/** Nova empresa a partir do modelo do ramo (spec 16.3, Nova empresa), com o primeiro administrador convidado. */
@Service
class PlatformCreateService {

	private final TenantProvisioner provisioner;
	private final PlatformTenantsService tenants;
	private final UserRepository users;
	private final InvitesService invites;
	private final AuditService audit;
	private final TransactionTemplate transactions;

	PlatformCreateService(TenantProvisioner provisioner, PlatformTenantsService tenants, UserRepository users,
			InvitesService invites, AuditService audit, TransactionTemplate transactions) {
		this.provisioner = provisioner;
		this.tenants = tenants;
		this.users = users;
		this.invites = invites;
		this.audit = audit;
		this.transactions = transactions;
	}

	Map<String, Object> create(PlatformInputs.CreateTenant in, Actor actor) {
		tenants.assertSlugFree(in.slug(), null);
		UUID tenantId;
		try {
			tenantId = transactions.execute(t -> provisioner.provision(in.name(), in.slug(), in.businessType(),
					in.timezone(), in.overrides()));
		}
		catch (DataIntegrityViolationException e) {
			throw PlatformTenantsService.slugTaken();
		}
		Map<String, Object> meta = new LinkedHashMap<>();
		meta.put("name", in.name());
		meta.put("slug", in.slug());
		meta.put("businessType", in.businessType().name());
		meta.put("timezone", in.timezone());
		meta.put("templateOverrides", in.overrideKeys());
		audit.record(AuditEntry.of("tenant.created", actor.userId(), tenantId, actor.ip()).withMetadata(meta));

		InviteLink invite = null;
		if (in.firstAdmin() != null) {
			String email = in.firstAdmin().email();
			// Usuário sem senha até aceitar o convite (spec 3.3): guarda o nome informado.
			if (in.firstAdmin().name() != null && users.findByEmail(email).isEmpty()) {
				users.save(new User(in.firstAdmin().name(), email, null));
			}
			invite = invites.create(tenantId, email, MembershipRole.ADMIN, InvitePurpose.INVITE, actor.userId());
			Map<String, Object> inviteMeta = new LinkedHashMap<>();
			inviteMeta.put("email", email);
			inviteMeta.put("role", "ADMIN");
			inviteMeta.put("inviteId", invite.id().toString());
			inviteMeta.put("firstAdmin", true);
			audit.record(AuditEntry.of("user.invited", actor.userId(), tenantId, actor.ip()).withMetadata(inviteMeta));
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("tenant", tenants.detail(tenantId));
		out.put("invite", invite);
		out.put("simulatorUrl", invites.webUrl(PlatformTenantsService.simulatorPath(in.slug())));
		return out;
	}
}
