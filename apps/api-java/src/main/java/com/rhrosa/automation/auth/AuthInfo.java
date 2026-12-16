package com.rhrosa.automation.auth;

import java.time.Instant;
import java.util.UUID;

/**
 * Quem está autenticado na requisição (principal do Spring Security). O tenant vem sempre do token
 * revalidado, nunca do cliente.
 */
public record AuthInfo(UUID userId, String name, String email, PlatformRole platformRole, UUID tenantId,
		MembershipRole role, Instant expiresAt, SupportInfo support) {

	/** Presente quando o operador está no painel da empresa em modo suporte. */
	public record SupportInfo(String reason) {
	}
}
