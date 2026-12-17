package com.rhrosa.automation.conversations;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TenantId;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Conversa de um contato num canal. Por ora só leitura: quem escreve é o runner das conversas (fatia de mensageria). */
@Entity
@Immutable
@Table(name = "conversations")
public class Conversation {

	@Id
	private UUID id;

	@TenantId
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "contact_id", nullable = false)
	private UUID contactId;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"ConversationStatus\"")
	private ConversationStatus status;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"ConversationMode\"")
	private ConversationMode mode;

	@Column(name = "last_message_at", nullable = false)
	private Instant lastMessageAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected Conversation() {
	}

	public UUID getId() { return id; }
	public UUID getContactId() { return contactId; }
	public ConversationStatus getStatus() { return status; }
	public ConversationMode getMode() { return mode; }
	public Instant getLastMessageAt() { return lastMessageAt; }
	public Instant getCreatedAt() { return createdAt; }
}
