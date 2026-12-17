package com.rhrosa.automation.automation;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TenantId;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import com.rhrosa.automation.engine.FlowContext;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Uma passada do contato pelo fluxo: etapa atual, contexto (JSON compatível com o NestJS) e prazo de inatividade. */
@Entity
@Table(name = "automation_executions")
public class AutomationExecution {

	@Id
	@GeneratedValue
	private UUID id;

	@TenantId
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "flow_id", nullable = false, updatable = false)
	private UUID flowId;

	@Column(name = "conversation_id", nullable = false, updatable = false)
	private UUID conversationId;

	@Column(name = "current_step", nullable = false)
	private String currentStep;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false, columnDefinition = "jsonb")
	private FlowContext context;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"ExecutionStatus\"")
	private ExecutionStatus status = ExecutionStatus.ACTIVE;

	@Column(name = "expires_at", nullable = false)
	private Instant expiresAt;

	@CreationTimestamp
	@Column(name = "started_at", nullable = false, updatable = false)
	private Instant startedAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected AutomationExecution() {
	}

	public AutomationExecution(UUID flowId, UUID conversationId, String currentStep, FlowContext context,
			Instant expiresAt) {
		this.flowId = flowId;
		this.conversationId = conversationId;
		this.currentStep = currentStep;
		this.context = context;
		this.expiresAt = expiresAt;
	}

	public UUID getId() { return id; }
	public UUID getConversationId() { return conversationId; }
	public String getCurrentStep() { return currentStep; }
	public FlowContext getContext() { return context; }
	public ExecutionStatus getStatus() { return status; }
	public Instant getExpiresAt() { return expiresAt; }
	public Instant getStartedAt() { return startedAt; }
	public Instant getUpdatedAt() { return updatedAt; }

	public boolean isExpiredAt(Instant now) { return !expiresAt.isAfter(now); }

	public void setStatus(ExecutionStatus status) { this.status = status; }
	public void setCurrentStep(String currentStep) { this.currentStep = currentStep; }
	public void setContext(FlowContext context) { this.context = context; }
	public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
}
