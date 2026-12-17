package com.rhrosa.automation.billing;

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

/** Um fato da vida da assinatura (somente inserção). Sem dado pessoal: só chaves, valores e datas. */
@Entity
@Table(name = "subscription_events")
public class SubscriptionEvent {

	@Id
	@GeneratedValue
	private UUID id;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(nullable = false, updatable = false)
	private String type;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false, updatable = false, columnDefinition = "jsonb")
	private Map<String, Object> data;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt = Instant.now();

	protected SubscriptionEvent() {
	}

	SubscriptionEvent(UUID tenantId, String type, Map<String, Object> data) {
		this.tenantId = tenantId;
		this.type = type;
		this.data = data;
	}

	public String getType() { return type; }
	public Map<String, Object> getData() { return data; }
	public Instant getCreatedAt() { return createdAt; }
}
