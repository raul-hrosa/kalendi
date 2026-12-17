package com.rhrosa.automation.tenant;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Configurações da empresa (1:1 com o tenant). A chave primária É o tenant: o acesso é sempre por
 * {@code TenantContext.current()}, nunca por um id vindo do cliente.
 */
@Entity
@Table(name = "tenant_settings")
public class TenantSettings {

	@Id
	@Column(name = "tenant_id")
	private UUID tenantId;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "business_hours", nullable = false, columnDefinition = "jsonb")
	private Map<String, List<Map<String, String>>> businessHours;

	@Column(name = "slot_interval_minutes", nullable = false)
	private int slotIntervalMinutes = 30;

	@Column(name = "min_lead_minutes", nullable = false)
	private int minLeadMinutes = 120;

	@Column(name = "booking_horizon_days", nullable = false)
	private int bookingHorizonDays = 14;

	@Column(name = "inactivity_timeout_minutes", nullable = false)
	private int inactivityTimeoutMinutes = 30;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false, columnDefinition = "jsonb")
	private Map<String, String> messages = Map.of();

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false, columnDefinition = "jsonb")
	private Map<String, String> vocabulary = Map.of();

	@Column(name = "simulator_enabled", nullable = false)
	private boolean simulatorEnabled = true;

	@Column(name = "simulator_access_code_hash")
	private String simulatorAccessCodeHash;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(name = "default_payment_rule", nullable = false, columnDefinition = "\"PaymentRule\"")
	private PaymentRule defaultPaymentRule = PaymentRule.PAY_LATER;

	@Column(name = "public_booking_enabled", nullable = false)
	private boolean publicBookingEnabled;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected TenantSettings() {
	}

	public UUID getTenantId() { return tenantId; }
	public Map<String, List<Map<String, String>>> getBusinessHours() { return businessHours; }
	public int getSlotIntervalMinutes() { return slotIntervalMinutes; }
	public int getMinLeadMinutes() { return minLeadMinutes; }
	public int getBookingHorizonDays() { return bookingHorizonDays; }
	public int getInactivityTimeoutMinutes() { return inactivityTimeoutMinutes; }
	public Map<String, String> getMessages() { return messages; }
	public Map<String, String> getVocabulary() { return vocabulary; }
	public boolean isSimulatorEnabled() { return simulatorEnabled; }
	public String getSimulatorAccessCodeHash() { return simulatorAccessCodeHash; }
	public PaymentRule getDefaultPaymentRule() { return defaultPaymentRule; }
	public boolean isPublicBookingEnabled() { return publicBookingEnabled; }
	public Instant getUpdatedAt() { return updatedAt; }

	public void setBusinessHours(Map<String, List<Map<String, String>>> businessHours) { this.businessHours = businessHours; }
	public void setSlotIntervalMinutes(int v) { this.slotIntervalMinutes = v; }
	public void setMinLeadMinutes(int v) { this.minLeadMinutes = v; }
	public void setBookingHorizonDays(int v) { this.bookingHorizonDays = v; }
	public void setInactivityTimeoutMinutes(int v) { this.inactivityTimeoutMinutes = v; }
	public void setMessages(Map<String, String> messages) { this.messages = messages; }
	public void setDefaultPaymentRule(PaymentRule v) { this.defaultPaymentRule = v; }
	public void setPublicBookingEnabled(boolean v) { this.publicBookingEnabled = v; }
	public void setVocabulary(Map<String, String> v) { this.vocabulary = v; }
	public void setSimulatorEnabled(boolean v) { this.simulatorEnabled = v; }
	public void setSimulatorAccessCodeHash(String v) { this.simulatorAccessCodeHash = v; }
}
