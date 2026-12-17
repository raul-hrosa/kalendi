package com.rhrosa.automation.conversations;

import java.util.Map;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Canal de uma empresa (simulador ou WhatsApp). Só o console da plataforma o altera (liga/desliga, endereço). Sem {@code @TenantId} de propósito: o canal é como a mensagem que
 * chega descobre a empresa (webhook, simulador), então é lido antes de existir tenant no contexto.
 */
@Entity
@Table(name = "channel_accounts")
public class ChannelAccount {

	@Id
	private UUID id;

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(name = "channel_type", nullable = false, columnDefinition = "\"ChannelType\"")
	private ChannelType channelType;

	@Column(name = "external_id", nullable = false)
	private String externalId;

	@Column(nullable = false)
	private boolean active;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false, columnDefinition = "jsonb")
	private Map<String, Object> config;

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private java.time.Instant createdAt;

	protected ChannelAccount() {
	}

	public UUID getId() { return id; }
	public UUID getTenantId() { return tenantId; }
	public ChannelType getChannelType() { return channelType; }
	public String getExternalId() { return externalId; }
	public boolean isActive() { return active; }
	public Map<String, Object> getConfig() { return config; }
	public java.time.Instant getCreatedAt() { return createdAt; }
	public void setActive(boolean active) { this.active = active; }
}
