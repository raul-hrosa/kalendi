package com.rhrosa.automation.auth;

import java.time.Instant;
import java.util.UUID;

/** Um usuário de uma empresa, como o console o lista. {@code active}: já definiu a senha. */
public record MemberRow(UUID userId, String name, String email, MembershipRole role, boolean active,
		Instant lastLoginAt, Instant createdAt) {
}
