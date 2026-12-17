package com.rhrosa.automation.appointments;

import java.math.BigDecimal;
import java.util.UUID;

import com.rhrosa.automation.common.time.Iso;

/** Agendamento como a API o devolve (contrato appointmentSchema). Datas em ISO com milissegundos. */
public record AppointmentView(UUID id, AppointmentStatus status, AppointmentSource source, String scheduledAt,
		String endsAt, String notes, String cancelledAt, UUID conversationId, AppointmentModality modality,
		String meetUrl, boolean meetAuto, boolean paid, BigDecimal price, SessionPrices.Source priceSource,
		String cancelReason, UUID seriesId, ContactRef contact,
		ServiceRef service, String createdAt, String updatedAt) {

	public record ContactRef(UUID id, String name, String phone) {
	}

	public record ServiceRef(UUID id, String name, int durationMinutes) {
	}

	public static AppointmentView of(Appointment a) {
		var contact = a.getContact();
		var service = a.getService();
		var effective = SessionPrices.of(a);
		return new AppointmentView(a.getId(), a.getStatus(), a.getSource(), Iso.format(a.getScheduledAt()),
				Iso.format(a.getEndsAt()), a.getNotes(), Iso.format(a.getCancelledAt()), a.getConversationId(),
				a.getModality(), a.getMeetUrl(), a.getGoogleEventId() != null, a.isPaid(), effective.amount(), effective.source(), a.getCancelReason(),
				a.getSeriesId(), new ContactRef(contact.getId(), contact.getName(), contact.getPhone()),
				new ServiceRef(service.getId(), service.getName(), service.getDurationMinutes()),
				Iso.format(a.getCreatedAt()), Iso.format(a.getUpdatedAt()));
	}
}
