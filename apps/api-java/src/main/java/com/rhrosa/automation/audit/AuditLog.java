package com.rhrosa.automation.audit;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Trilha de auditoria (somente inserção). O tenant vai explícito: a tabela é da plataforma. */
@Entity
@Table(name = "audit_logs")
public class AuditLog {

	@Id
	@GeneratedValue
	private UUID id;

	@Column(name = "actor_user_id", nullable = false, updatable = false)
	private UUID actorUserId;

	@Column(name = "tenant_id", updatable = false)
	private UUID tenantId;

	@Column(nullable = false, updatable = false)
	private String action;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false, updatable = false, columnDefinition = "jsonb")
	private Map<String, Object> metadata;

	@Column(name = "via_support_session", nullable = false, updatable = false)
	private boolean viaSupportSession;

	@Column(updatable = false)
	private String ip;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt = Instant.now();

	protected AuditLog() {
	}

	AuditLog(AuditEntry entry, boolean viaSupportSession) {
		this.actorUserId = entry.actorUserId();
		this.tenantId = entry.tenantId();
		this.action = entry.action();
		this.metadata = entry.metadata() == null ? Map.of() : entry.metadata();
		this.viaSupportSession = viaSupportSession;
		this.ip = entry.ip();
	}

	public UUID getId() { return id; }
	public Instant getCreatedAt() { return createdAt; }
	public UUID getActorUserId() { return actorUserId; }
	public UUID getTenantId() { return tenantId; }
	public String getAction() { return action; }
	public Map<String, Object> getMetadata() { return metadata; }
	public boolean isViaSupportSession() { return viaSupportSession; }
	public String getIp() { return ip; }
}
