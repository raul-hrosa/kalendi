package com.rhrosa.automation.auth;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.tenant.Tenant;

/** Resposta de login, /auth/me e /auth/switch-tenant. O token vai só no cookie. */
public record SessionResponse(SessionUser user, MembershipDto activeTenant, List<MembershipDto> memberships,
		String expiresAt, SupportSession supportSession) {

	public record SessionUser(UUID id, String name, String email, PlatformRole platformRole) {
	}

	/** Vínculo do usuário com uma empresa. */
	public record MembershipDto(UUID tenantId, String tenantName, String tenantSlug,
			Tenant.BusinessType businessType, Tenant.Status tenantStatus, MembershipRole role) {

		static MembershipDto of(Membership m) {
			Tenant t = m.getTenant();
			return new MembershipDto(t.getId(), t.getName(), t.getSlug(), t.getBusinessType(), t.getStatus(),
					m.getRole());
		}
	}

	public record SupportSession(UUID tenantId, String reason, String expiresAt) {
	}

	static String iso(Instant instant) {
		return Iso.format(instant);
	}
}
