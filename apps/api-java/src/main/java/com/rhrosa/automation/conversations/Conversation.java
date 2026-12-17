package com.rhrosa.automation.conversations;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TenantId;
import org.hibernate.type.SqlTypes;

import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.common.persistence.AuditedEntity;
import com.rhrosa.automation.contacts.Contact;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Conversa de um contato num canal. No máximo uma aberta por contato e canal (índice único parcial do banco).
 * Quem escreve é o runner do motor, o atendente do painel e a entrada de mensagens.
 */
@Entity
@Table(name = "conversations")
public class Conversation extends AuditedEntity {

	@Id
	@GeneratedValue
	private UUID id;

	@TenantId
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "contact_id", nullable = false, updatable = false)
	private Contact contact;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "channel_account_id", nullable = false, updatable = false)
	private ChannelAccount channelAccount;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"ConversationStatus\"")
	private ConversationStatus status = ConversationStatus.OPEN;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"ConversationMode\"")
	private ConversationMode mode = ConversationMode.BOT;

	@Column(name = "handed_off_at")
	private Instant handedOffAt;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "assigned_user_id")
	private User assignedUser;

	@Column(name = "last_message_at", nullable = false)
	private Instant lastMessageAt = Instant.now();

	@Column(name = "last_inbound_at")
	private Instant lastInboundAt;

	@Column(name = "closed_at")
	private Instant closedAt;

	protected Conversation() {
	}

	public Conversation(Contact contact, ChannelAccount channelAccount) {
		this.contact = contact;
		this.channelAccount = channelAccount;
	}

	public UUID getId() { return id; }
	public UUID getTenantId() { return tenantId; }
	public Contact getContact() { return contact; }
	public ChannelAccount getChannelAccount() { return channelAccount; }
	public ConversationStatus getStatus() { return status; }
	public ConversationMode getMode() { return mode; }
	public Instant getHandedOffAt() { return handedOffAt; }
	public User getAssignedUser() { return assignedUser; }
	public Instant getLastMessageAt() { return lastMessageAt; }
	public Instant getLastInboundAt() { return lastInboundAt; }
	public Instant getClosedAt() { return closedAt; }

	public boolean isOpen() { return status == ConversationStatus.OPEN; }
	public boolean isBotMode() { return mode == ConversationMode.BOT; }

	/** Registra uma mensagem enviada ou recebida. */
	public void touch(Instant at) {
		this.lastMessageAt = at;
	}

	public void receivedAt(Instant at) {
		this.lastMessageAt = at;
		this.lastInboundAt = at;
	}

	/** O bot transferiu a conversa (comando do contato ou erro): marca o momento, sem atendente ainda. */
	public void handOffByBot(Instant at) {
		this.mode = ConversationMode.HUMAN;
		this.handedOffAt = at;
	}

	/** Um atendente assumiu: a primeira passagem para humano marca o momento e a conversa fica com ele. */
	public void assignTo(User assignee, Instant at) {
		this.mode = ConversationMode.HUMAN;
		if (this.handedOffAt == null) {
			this.handedOffAt = at;
		}
		this.assignedUser = assignee;
	}

	public void returnToBot() {
		this.mode = ConversationMode.BOT;
		this.assignedUser = null;
	}

	public void close(Instant at) {
		this.status = ConversationStatus.CLOSED;
		this.closedAt = at;
	}
}
