package com.rhrosa.automation.invites;

import java.time.Instant;
import java.util.UUID;

import com.rhrosa.automation.auth.MembershipRole;

/** Link recém-gerado: o único momento em que o token em claro existe. */
public record InviteLink(UUID id, String email, MembershipRole role, InvitePurpose purpose, Instant expiresAt,
		String token, String url) {
}
