package com.rhrosa.automation.series;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TenantId;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import com.rhrosa.automation.appointments.AppointmentModality;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Atendimento semanal recorrente de um paciente. Encerrar é a única mudança por ora; a criação vem com o módulo de séries. */
@Entity
@Table(name = "appointment_series")
public class AppointmentSeries {

	@Id
	@UuidGenerator
	private UUID id;

	@TenantId
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "contact_id", nullable = false)
	private UUID contactId;

	@Column(name = "service_id", nullable = false)
	private UUID serviceId;

	/** 1 = segunda ... 7 = domingo. */
	@Column(nullable = false)
	private int weekday;

	@Column(name = "start_time", nullable = false)
	private String startTime;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"AppointmentModality\"")
	private AppointmentModality modality;

	@Column(name = "starts_on", nullable = false)
	private LocalDate startsOn;

	@Column(name = "session_count", nullable = false)
	private int sessionCount;

	@Column(name = "ended_at")
	private Instant endedAt;

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;

	protected AppointmentSeries() {
	}

	public AppointmentSeries(UUID contactId, UUID serviceId, int weekday, String startTime, AppointmentModality modality,
			LocalDate startsOn, int sessionCount) {
		this.contactId = contactId;
		this.serviceId = serviceId;
		this.weekday = weekday;
		this.startTime = startTime;
		this.modality = modality;
		this.startsOn = startsOn;
		this.sessionCount = sessionCount;
	}

	public UUID getId() { return id; }
	public UUID getContactId() { return contactId; }
	public UUID getServiceId() { return serviceId; }
	public int getWeekday() { return weekday; }
	public String getStartTime() { return startTime; }
	public AppointmentModality getModality() { return modality; }
	public LocalDate getStartsOn() { return startsOn; }
	public int getSessionCount() { return sessionCount; }
	public Instant getEndedAt() { return endedAt; }

	/** Encerra a série: não gera mais sessões. */
	public void end(Instant at) { this.endedAt = at; }
	public Instant getCreatedAt() { return createdAt; }
}
