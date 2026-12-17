package com.rhrosa.automation.contacts;

import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import com.rhrosa.automation.appointments.Appointment;
import com.rhrosa.automation.appointments.AppointmentModality;
import com.rhrosa.automation.appointments.SessionPrices;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.series.AppointmentSeries;
import com.rhrosa.automation.tenant.PaymentRule;

/** Exportação dos dados de um paciente (LGPD): tudo o que o sistema guarda sobre ele. */
public record PatientExport(String exportedAt, ContactData contact, List<SessionData> appointments,
		List<SeriesData> series) {

	public record ContactData(String name, String phone, String email, PaymentRule paymentRule,
			BigDecimal sessionPrice, String createdAt) {
	}

	public record SessionData(UUID id, String scheduledAt, String endsAt, String status, AppointmentModality modality,
			boolean paid, BigDecimal price, String notes, String cancelReason, String meetUrl) {

		static SessionData of(Appointment a) {
			return new SessionData(a.getId(), Iso.format(a.getScheduledAt()), Iso.format(a.getEndsAt()),
					a.getStatus().name(), a.getModality(), a.isPaid(), SessionPrices.of(a).amount(), a.getNotes(), a.getCancelReason(),
					a.getMeetUrl());
		}
	}

	public record SeriesData(UUID id, int weekday, String startTime, AppointmentModality modality, String startsOn,
			int sessionCount, String endedAt) {

		static SeriesData of(AppointmentSeries s) {
			return new SeriesData(s.getId(), s.getWeekday(), s.getStartTime(), s.getModality(),
					Iso.format(s.getStartsOn().atStartOfDay().toInstant(ZoneOffset.UTC)), s.getSessionCount(),
					Iso.format(s.getEndedAt()));
		}
	}

	static PatientExport of(java.time.Instant exportedAt, Contact c, List<Appointment> appointments,
			List<AppointmentSeries> series) {
		return new PatientExport(Iso.format(exportedAt),
				new ContactData(c.getName(), c.getPhone(), c.getEmail(), c.getPaymentRule(),
						c.getSessionPrice(), Iso.format(c.getCreatedAt())),
				appointments.stream().map(SessionData::of).toList(), series.stream().map(SeriesData::of).toList());
	}
}
