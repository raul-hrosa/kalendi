package com.rhrosa.automation.automation;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TenantId;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Cada mudança de etapa do fluxo, para o funil registrar onde as conversas param. */
@Entity
@Immutable
@Table(name = "automation_events")
public class AutomationEvent {

	@Id
	@GeneratedValue
	private UUID id;

	@TenantId
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "execution_id", nullable = false)
	private UUID executionId;

	@Column(name = "conversation_id", nullable = false)
	private UUID conversationId;

	@Column(name = "from_step")
	private String fromStep;

	@Column(name = "to_step", nullable = false)
	private String toStep;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"EventReason\"")
	private EventReason reason;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected AutomationEvent() {
	}

	public AutomationEvent(UUID executionId, UUID conversationId, String fromStep, String toStep, EventReason reason) {
		this.executionId = executionId;
		this.conversationId = conversationId;
		this.fromStep = fromStep;
		this.toStep = toStep;
		this.reason = reason;
	}

	public UUID getId() { return id; }
	public UUID getExecutionId() { return executionId; }
	public String getFromStep() { return fromStep; }
	public String getToStep() { return toStep; }
	public EventReason getReason() { return reason; }
	public Instant getCreatedAt() { return createdAt; }
}
