package com.rhrosa.automation.billing;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Plano ou complemento contratado, com o preço da hora da compra. Vale entre {@code startsAt} e {@code endsAt}
 * (nulo = sem fim): remoções e downgrades ficam agendados para o fim do período pago.
 */
@Entity
@Table(name = "subscription_items")
public class SubscriptionItem {

	@Id
	@GeneratedValue
	private UUID id;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false)
	private ItemKind kind;

	@Column(name = "item_key", nullable = false, updatable = false)
	private String itemKey;

	@Column(name = "price_cents", nullable = false, updatable = false)
	private int priceCents;

	@Column(name = "starts_at", nullable = false, updatable = false)
	private Instant startsAt;

	@Column(name = "ends_at")
	private Instant endsAt;

	protected SubscriptionItem() {
	}

	public SubscriptionItem(UUID tenantId, ItemKind kind, String itemKey, int priceCents, Instant startsAt) {
		this.tenantId = tenantId;
		this.kind = kind;
		this.itemKey = itemKey;
		this.priceCents = priceCents;
		this.startsAt = startsAt;
	}

	public UUID getId() { return id; }
	public UUID getTenantId() { return tenantId; }
	public ItemKind getKind() { return kind; }
	public String getItemKey() { return itemKey; }
	public int getPriceCents() { return priceCents; }
	public Instant getStartsAt() { return startsAt; }
	public Instant getEndsAt() { return endsAt; }

	/** Ativo agora: já começou e ainda não terminou. */
	public boolean isActiveAt(Instant now) {
		return !startsAt.isAfter(now) && (endsAt == null || endsAt.isAfter(now));
	}

	/** Segue valendo nos próximos ciclos (inclui o que ainda vai começar). */
	public boolean isForward() {
		return endsAt == null;
	}

	/** Ainda não começou e não foi cancelado. */
	public boolean isScheduled(Instant now) {
		return startsAt.isAfter(now) && endsAt == null;
	}

	public void endAt(Instant instant) {
		this.endsAt = instant;
	}

	/** Desfaz um fim agendado. */
	public void reopen() {
		this.endsAt = null;
	}
}
