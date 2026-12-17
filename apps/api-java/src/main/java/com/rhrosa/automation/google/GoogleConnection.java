package com.rhrosa.automation.google;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A conta Google que a empresa conectou (uma por empresa). Sem {@code @TenantId}: o retorno do OAuth e o envio
 * assíncrono do Meet buscam sempre pelo {@code tenant_id}, de forma explícita.
 */
@Entity
@Table(name = "google_connections")
public class GoogleConnection {

	@Id
	@GeneratedValue
	private UUID id;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "google_email", nullable = false)
	private String googleEmail;

	@Column(name = "refresh_token_sealed", nullable = false)
	private String refreshTokenSealed;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"GoogleConnectionStatus\"")
	private GoogleConnectionStatus status = GoogleConnectionStatus.CONNECTED;

	@CreationTimestamp
	@Column(name = "connected_at", nullable = false, updatable = false)
	private Instant connectedAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected GoogleConnection() {
	}

	public GoogleConnection(UUID tenantId, String googleEmail, String refreshTokenSealed) {
		this.tenantId = tenantId;
		this.googleEmail = googleEmail;
		this.refreshTokenSealed = refreshTokenSealed;
	}

	public UUID getTenantId() { return tenantId; }
	public String getGoogleEmail() { return googleEmail; }
	public String getRefreshTokenSealed() { return refreshTokenSealed; }
	public GoogleConnectionStatus getStatus() { return status; }

	/** Reconectar troca a conta e o token e tira a conexão do estado quebrado. */
	public void reconnect(String googleEmail, String refreshTokenSealed) {
		this.googleEmail = googleEmail;
		this.refreshTokenSealed = refreshTokenSealed;
		this.status = GoogleConnectionStatus.CONNECTED;
	}
}
