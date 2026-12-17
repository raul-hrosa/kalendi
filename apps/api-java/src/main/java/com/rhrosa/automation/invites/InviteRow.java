package com.rhrosa.automation.invites;

import java.time.Instant;
import java.util.UUID;

import com.rhrosa.automation.auth.MembershipRole;

/** Convite ou link de redefinição, sem o token (que só existe em claro ao ser gerado). */
public record InviteRow(UUID id, String email, MembershipRole role, InvitePurpose purpose, Instant expiresAt,
		Instant usedAt, Instant createdAt, UUID createdById, String createdByName) {
}
