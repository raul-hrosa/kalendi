package com.rhrosa.automation.audit;

import java.util.Map;
import java.util.UUID;

/**
 * Um registro de auditoria. {@code action} segue o formato {@code entidade.verbo}. {@code viaSupportSession}
 * força a marcação de suporte; nulo, ela vem da sessão autenticada.
 */
public record AuditEntry(String action, UUID actorUserId, UUID tenantId, Map<String, Object> metadata, String ip,
		Boolean viaSupportSession) {

	public static AuditEntry of(String action, UUID actorUserId, UUID tenantId, String ip) {
		return new AuditEntry(action, actorUserId, tenantId, null, ip, null);
	}

	public AuditEntry withMetadata(Map<String, Object> metadata) {
		return new AuditEntry(action, actorUserId, tenantId, metadata, ip, viaSupportSession);
	}

	public AuditEntry viaSupport() {
		return new AuditEntry(action, actorUserId, tenantId, metadata, ip, true);
	}
}
