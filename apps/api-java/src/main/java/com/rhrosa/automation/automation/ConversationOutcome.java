package com.rhrosa.automation.automation;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.TenantId;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** O que a conversa rendeu (agendamento criado, dúvida respondida...), para o painel de resultados. */
@Entity
@Immutable
@Table(name = "conversation_outcomes")
public class ConversationOutcome {

	@Id
	@GeneratedValue
	private UUID id;

	@TenantId
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "conversation_id", nullable = false)
	private UUID conversationId;

	@Column(name = "execution_id")
	private UUID executionId;

	@Column(name = "module_key", nullable = false)
	private String moduleKey;

	@Column(nullable = false)
	private String type;

	@Column(name = "ref_id")
	private UUID refId;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected ConversationOutcome() {
	}

	public ConversationOutcome(UUID conversationId, UUID executionId, String moduleKey, String type, UUID refId) {
		this.conversationId = conversationId;
		this.executionId = executionId;
		this.moduleKey = moduleKey;
		this.type = type;
		this.refId = refId;
	}

	public UUID getId() { return id; }
}
