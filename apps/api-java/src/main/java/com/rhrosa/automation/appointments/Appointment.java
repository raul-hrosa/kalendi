package com.rhrosa.automation.appointments;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TenantId;
import org.hibernate.type.SqlTypes;

import com.rhrosa.automation.common.persistence.AuditedEntity;
import com.rhrosa.automation.contacts.Contact;
import com.rhrosa.automation.services.ServiceOffering;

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

/** Agendamento. A sobreposição de horários é barrada pela exclusion constraint do banco. */
@Entity
@Table(name = "appointments")
public class Appointment extends AuditedEntity {

	@Id
	@GeneratedValue
	private UUID id;

	@TenantId
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "contact_id", nullable = false)
	private Contact contact;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "service_id", nullable = false)
	private ServiceOffering service;

	@Column(name = "conversation_id")
	private UUID conversationId;

	@Column(name = "series_id")
	private UUID seriesId;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"AppointmentSource\"")
	private AppointmentSource source;

	@Column(name = "scheduled_at", nullable = false)
	private Instant scheduledAt;

	@Column(name = "ends_at", nullable = false)
	private Instant endsAt;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"AppointmentStatus\"")
	private AppointmentStatus status = AppointmentStatus.CONFIRMED;

	private String notes;

	@Column(name = "cancelled_at")
	private Instant cancelledAt;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"AppointmentModality\"")
	private AppointmentModality modality = AppointmentModality.IN_PERSON;

	@Column(name = "meet_url")
	private String meetUrl;

	/** Id do evento do Google Agenda, só quando o link foi criado automaticamente. */
	@Column(name = "google_event_id")
	private String googleEventId;

	@Column(nullable = false)
	private boolean paid;

	@Column(name = "paid_at")
	private Instant paidAt;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(name = "paid_via", columnDefinition = "\"PaymentOrigin\"")
	private PaymentOrigin paidVia;

	/** Valor desta sessão, se for diferente do combinado; gravado quando a sessão é realizada. */
	private BigDecimal price;

	@Column(name = "cancel_reason")
	private String cancelReason;

	protected Appointment() {
	}

	public Appointment(Contact contact, ServiceOffering service, AppointmentSource source, Instant scheduledAt,
			Instant endsAt, AppointmentStatus status, String notes, AppointmentModality modality) {
		this.contact = contact;
		this.service = service;
		this.source = source;
		this.scheduledAt = scheduledAt;
		this.endsAt = endsAt;
		this.status = status;
		this.notes = notes;
		this.modality = modality;
	}

	public UUID getId() { return id; }
	public UUID getTenantId() { return tenantId; }
	public Contact getContact() { return contact; }
	public ServiceOffering getService() { return service; }
	public UUID getConversationId() { return conversationId; }
	public UUID getSeriesId() { return seriesId; }
	public AppointmentSource getSource() { return source; }
	public Instant getScheduledAt() { return scheduledAt; }
	public Instant getEndsAt() { return endsAt; }
	public AppointmentStatus getStatus() { return status; }
	public String getNotes() { return notes; }
	public Instant getCancelledAt() { return cancelledAt; }
	public AppointmentModality getModality() { return modality; }
	public String getMeetUrl() { return meetUrl; }
	public String getGoogleEventId() { return googleEventId; }
	public boolean isPaid() { return paid; }
	public Instant getPaidAt() { return paidAt; }
	public PaymentOrigin getPaidVia() { return paidVia; }
	public String getCancelReason() { return cancelReason; }
	public BigDecimal getPrice() { return price; }
	public void setPrice(BigDecimal price) { this.price = price; }

	public void setStatus(AppointmentStatus status) { this.status = status; }
	public void setConversationId(UUID conversationId) { this.conversationId = conversationId; }
	public void setSeriesId(UUID seriesId) { this.seriesId = seriesId; }
	public void setNotes(String notes) { this.notes = notes; }
	public void setModality(AppointmentModality modality) { this.modality = modality; }
	public void setMeetUrl(String meetUrl) { this.meetUrl = meetUrl; }
	public void setSchedule(Instant scheduledAt, Instant endsAt) {
		this.scheduledAt = scheduledAt;
		this.endsAt = endsAt;
	}
	public void setCancelled(Instant at, String reason) {
		this.cancelledAt = at;
		this.cancelReason = reason;
	}

	public void applyPayment(PaymentChange.Patch patch) {
		this.paid = patch.paid();
		this.paidAt = patch.paidAt();
		this.paidVia = patch.paidVia();
	}
}
