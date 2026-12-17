package com.rhrosa.automation.platform;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.audit.AuditLog;
import com.rhrosa.automation.audit.AuditLogRepository;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.Like;
import com.rhrosa.automation.tenant.Tenant;

/** Trilha de auditoria do console: filtros por empresa, autor, ação e período; mais recentes primeiro. */
@Service
class PlatformAuditService {

	private static final Instant ANY = Instant.EPOCH;

	/** Os filtros já validados; {@code null} é "sem filtro". */
	record Query(UUID tenantId, String actor, String action, Instant from, Instant to, UUID cursor, int limit) {
	}

	private final AuditLogRepository logs;

	PlatformAuditService(AuditLogRepository logs) {
		this.logs = logs;
	}

	@Transactional(readOnly = true)
	Map<String, Object> page(Query q) {
		String actor = q.actor() == null ? "" : q.actor().trim();
		UUID actorId = actorId(actor);
		AuditLog cursor = q.cursor() == null ? null : logs.findById(q.cursor()).orElse(null);
		Map<String, Object> out = new LinkedHashMap<>();
		if (q.cursor() != null && cursor == null) {
			out.put("items", List.of());
			out.put("nextCursor", null);
			return out;
		}
		List<Object[]> rows = logs.findPage(q.tenantId() != null, q.tenantId() == null ? new UUID(0, 0) : q.tenantId(),
				q.action() != null && !q.action().isBlank(),
				q.action() == null ? "" : Like.startsWith(q.action().trim()), actorId != null,
				actorId == null ? new UUID(0, 0) : actorId, !actor.isEmpty() && actorId == null,
				Like.contains(actor.toLowerCase(Locale.ROOT)), q.from() != null, q.from() == null ? ANY : q.from(),
				q.to() != null, q.to() == null ? ANY : q.to(), cursor != null,
				cursor == null ? ANY : cursor.getCreatedAt(), cursor == null ? new UUID(0, 0) : cursor.getId(),
				PageRequest.of(0, q.limit() + 1));
		List<Object[]> page = rows.subList(0, Math.min(rows.size(), q.limit()));
		out.put("items", page.stream().map(PlatformAuditService::entry).toList());
		out.put("nextCursor", rows.size() > q.limit() ? ((AuditLog) page.get(page.size() - 1)[0]).getId() : null);
		return out;
	}

	private static UUID actorId(String actor) {
		try {
			return actor.length() == 36 ? UUID.fromString(actor) : null;
		}
		catch (IllegalArgumentException e) {
			return null;
		}
	}

	private static Map<String, Object> entry(Object[] row) {
		AuditLog log = (AuditLog) row[0];
		User actor = (User) row[1];
		Tenant tenant = (Tenant) row[2];
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("id", log.getId());
		out.put("action", log.getAction());
		out.put("actor", Map.of("id", actor.getId(), "name", actor.getName(), "email", actor.getEmail()));
		out.put("tenant", tenant == null ? null : Map.of("id", tenant.getId(), "name", tenant.getName(), "slug", tenant.getSlug()));
		out.put("metadata", log.getMetadata());
		out.put("viaSupportSession", log.isViaSupportSession());
		out.put("ip", log.getIp());
		out.put("createdAt", Iso.format(log.getCreatedAt()));
		return out;
	}
}
