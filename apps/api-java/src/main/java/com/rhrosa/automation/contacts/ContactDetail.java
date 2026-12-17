package com.rhrosa.automation.contacts;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import com.rhrosa.automation.appointments.Appointment;
import com.rhrosa.automation.appointments.AppointmentSource;
import com.rhrosa.automation.appointments.AppointmentStatus;
import com.rhrosa.automation.appointments.AppointmentView.ServiceRef;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.tenant.PaymentRule;

/** Detalhe do contato: os agendamentos mais recentes primeiro (até 20). */
public record ContactDetail(UUID id, String name, String phone, String email, PaymentRule paymentRule,
		BigDecimal sessionPrice, String createdAt, String updatedAt, List<SessionRef> appointments) {

	public record SessionRef(UUID id, String scheduledAt, String endsAt, AppointmentStatus status,
			AppointmentSource source, ServiceRef service) {

		static SessionRef of(Appointment a) {
			var s = a.getService();
			return new SessionRef(a.getId(), Iso.format(a.getScheduledAt()), Iso.format(a.getEndsAt()), a.getStatus(),
					a.getSource(), new ServiceRef(s.getId(), s.getName(), s.getDurationMinutes()));
		}
	}

	static ContactDetail of(ContactView c, List<Appointment> appointments) {
		return new ContactDetail(c.id(), c.name(), c.phone(), c.email(), c.paymentRule(), c.sessionPrice(), c.createdAt(),
				c.updatedAt(), appointments.stream().map(SessionRef::of).toList());
	}
}
