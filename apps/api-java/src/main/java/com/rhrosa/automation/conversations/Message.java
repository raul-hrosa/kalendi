package com.rhrosa.automation.conversations;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TenantId;
import org.hibernate.type.SqlTypes;

import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.usage.BillableCategory;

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

/** Uma mensagem da conversa (do contato, do bot, do atendente ou do sistema). */
@Entity
@Table(name = "messages")
public class Message {

	@Id
	@GeneratedValue
	private UUID id;

	/** Ordem total das mensagens, dada pelo banco: cursor do polling do painel e do simulador. */
	@Column(insertable = false, updatable = false)
	private Long seq;

	@TenantId
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "conversation_id", nullable = false, updatable = false)
	private Conversation conversation;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, updatable = false, columnDefinition = "\"MessageDirection\"")
	private MessageDirection direction;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(name = "sender_type", nullable = false, updatable = false, columnDefinition = "\"SenderType\"")
	private SenderType senderType;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "sender_user_id", updatable = false)
	private User senderUser;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(name = "message_type", nullable = false, updatable = false, columnDefinition = "\"MessageType\"")
	private MessageType messageType;

	@Column(nullable = false, updatable = false)
	private String content;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(updatable = false, columnDefinition = "jsonb")
	private Map<String, Object> payload;

	@Column(name = "external_id")
	private String externalId;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(name = "delivery_status", nullable = false, columnDefinition = "\"DeliveryStatus\"")
	private DeliveryStatus deliveryStatus;

	/** Categoria de cobrança da Meta, definida na primeira entrega confirmada (spec 4.5, custos). */
	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(name = "billable_category", columnDefinition = "\"BillableCategory\"")
	private BillableCategory billableCategory;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected Message() {
	}

	public Message(Conversation conversation, MessageDirection direction, SenderType senderType, User senderUser,
			MessageType messageType, String content, Map<String, Object> payload, String externalId,
			DeliveryStatus deliveryStatus) {
		this.conversation = conversation;
		this.direction = direction;
		this.senderType = senderType;
		this.senderUser = senderUser;
		this.messageType = messageType;
		this.content = content;
		this.payload = payload;
		this.externalId = externalId;
		this.deliveryStatus = deliveryStatus;
	}

	public UUID getId() { return id; }
	public Long getSeq() { return seq; }
	public Conversation getConversation() { return conversation; }
	public MessageDirection getDirection() { return direction; }
	public SenderType getSenderType() { return senderType; }
	public User getSenderUser() { return senderUser; }
	public MessageType getMessageType() { return messageType; }
	public String getContent() { return content; }
	public Map<String, Object> getPayload() { return payload; }
	public String getExternalId() { return externalId; }
	public DeliveryStatus getDeliveryStatus() { return deliveryStatus; }
	public BillableCategory getBillableCategory() { return billableCategory; }
	public Instant getCreatedAt() { return createdAt; }

	public void setDeliveryStatus(DeliveryStatus deliveryStatus) { this.deliveryStatus = deliveryStatus; }
	public void setExternalId(String externalId) { this.externalId = externalId; }
}
