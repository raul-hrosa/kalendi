package com.rhrosa.automation.usage;

import java.io.Serializable;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TenantId;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/** Consumo de mensagens de um canal num mês, por categoria. Por ora só leitura (a gravação vem com o envio real). */
@Entity
@Table(name = "usage_counters")
public class UsageCounter {

	@Embeddable
	public record Key(@Column(name = "channel_account_id") UUID channelAccountId,
			@JdbcTypeCode(SqlTypes.CHAR) @Column(name = "period", length = 7) String period,
			@Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.NAMED_ENUM) @Column(name = "category",
					columnDefinition = "\"BillableCategory\"") BillableCategory category) implements Serializable {
	}

	@EmbeddedId
	private Key id;

	@TenantId
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "delivered_count", nullable = false)
	private int deliveredCount;

	@Column(name = "free_count", nullable = false)
	private int freeCount;

	@Column(name = "estimated_cost_cents", nullable = false)
	private int estimatedCostCents;

	protected UsageCounter() {
	}

	public Key getId() { return id; }
}
