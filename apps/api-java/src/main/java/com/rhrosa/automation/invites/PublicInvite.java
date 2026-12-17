package com.rhrosa.automation.invites;

import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.tenant.Tenant;

/** GET /auth/invites/{token}: dados públicos do convite. {@code accountExists}: o e-mail já tem senha. */
public record PublicInvite(InvitePurpose purpose, String email, MembershipRole role, TenantInfo tenant,
		boolean accountExists, String name, String expiresAt) {

	public record TenantInfo(String name, Tenant.BusinessType businessType) {
	}
}
