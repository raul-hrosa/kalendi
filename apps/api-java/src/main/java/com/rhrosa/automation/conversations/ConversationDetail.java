package com.rhrosa.automation.conversations;

import java.util.List;
import java.util.UUID;

import com.rhrosa.automation.appointments.Appointment;
import com.rhrosa.automation.appointments.AppointmentSource;
import com.rhrosa.automation.appointments.AppointmentStatus;
import com.rhrosa.automation.appointments.AppointmentView.ServiceRef;
import com.rhrosa.automation.common.time.Iso;

/** Detalhe da conversa: tudo da lista, mais o e-mail do contato, a janela de resposta e os agendamentos. */
public record ConversationDetail(UUID id, ConversationStatus status, ConversationMode mode, ChannelType channelType,
		DetailContact contact, UserRef assignedUser, ConversationListItem.LastMessage lastMessage,
		String lastMessageAt, String handedOffAt, String closedAt, String createdAt,
		ConversationListItem.ExecutionSummary execution, String lastInboundAt, String replyWindowEndsAt,
		List<ContactAppointment> appointments) {

	public record DetailContact(UUID id, String name, String phone, String email) {
	}

	public record ContactAppointment(UUID id, String scheduledAt, String endsAt, AppointmentStatus status,
			AppointmentSource source, ServiceRef service) {

		static ContactAppointment of(Appointment a) {
			var s = a.getService();
			return new ContactAppointment(a.getId(), Iso.format(a.getScheduledAt()), Iso.format(a.getEndsAt()),
					a.getStatus(), a.getSource(), new ServiceRef(s.getId(), s.getName(), s.getDurationMinutes()));
		}
	}

	static ConversationDetail of(ConversationListItem item, Conversation c, String windowEnds,
			List<Appointment> appointments) {
		var contact = c.getContact();
		return new ConversationDetail(item.id(), item.status(), item.mode(), item.channelType(),
				new DetailContact(contact.getId(), contact.getName(), contact.getPhone(), contact.getEmail()),
				item.assignedUser(), item.lastMessage(), item.lastMessageAt(), item.handedOffAt(), item.closedAt(),
				item.createdAt(), item.execution(), Iso.format(c.getLastInboundAt()), windowEnds,
				appointments.stream().map(ContactAppointment::of).toList());
	}
}
