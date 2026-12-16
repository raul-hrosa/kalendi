package com.rhrosa.automation.audit;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import com.rhrosa.automation.auth.AuthInfo;

/** Grava a trilha de auditoria. Numa sessão de suporte, marca o registro sozinho. */
@Service
public class AuditService {

	private final AuditLogRepository logs;

	AuditService(AuditLogRepository logs) {
		this.logs = logs;
	}

	public void record(AuditEntry entry) {
		boolean viaSupport = entry.viaSupportSession() != null ? entry.viaSupportSession() : inSupportSession();
		logs.save(new AuditLog(entry, viaSupport));
	}

	private static boolean inSupportSession() {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		return auth != null && auth.getPrincipal() instanceof AuthInfo info && info.support() != null;
	}
}
