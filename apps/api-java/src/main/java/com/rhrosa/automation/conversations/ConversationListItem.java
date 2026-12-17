package com.rhrosa.automation.conversations;

import java.util.UUID;

import com.rhrosa.automation.appointments.AppointmentView.ContactRef;
import com.rhrosa.automation.automation.AutomationExecution;
import com.rhrosa.automation.automation.ExecutionStatus;
import com.rhrosa.automation.common.time.Iso;

/** Uma conversa na lista do painel (contrato conversationListItemSchema). */
public record ConversationListItem(UUID id, ConversationStatus status, ConversationMode mode,
		ChannelType channelType, ContactRef contact, UserRef assignedUser, LastMessage lastMessage,
		String lastMessageAt, String handedOffAt, String closedAt, String createdAt, ExecutionSummary execution) {

	public record LastMessage(String content, SenderType senderType, String createdAt) {

		static LastMessage of(Message m) {
			return m == null ? null : new LastMessage(m.getContent(), m.getSenderType(), Iso.format(m.getCreatedAt()));
		}
	}

	/** O estado do fluxo na conversa: a execução mais recente. */
	public record ExecutionSummary(UUID id, String currentStep, ExecutionStatus status, String startedAt,
			String updatedAt, String expiresAt) {

		static ExecutionSummary of(AutomationExecution e) {
			return e == null ? null : new ExecutionSummary(e.getId(), e.getCurrentStep(), e.getStatus(),
					Iso.format(e.getStartedAt()), Iso.format(e.getUpdatedAt()), Iso.format(e.getExpiresAt()));
		}
	}

	static ContactRef contactOf(Conversation c) {
		return new ContactRef(c.getContact().getId(), c.getContact().getName(), c.getContact().getPhone());
	}

	static ConversationListItem of(Conversation c, Message last, AutomationExecution execution) {
		return new ConversationListItem(c.getId(), c.getStatus(), c.getMode(), c.getChannelAccount().getChannelType(),
				contactOf(c), UserRef.of(c.getAssignedUser()), LastMessage.of(last), Iso.format(c.getLastMessageAt()),
				Iso.format(c.getHandedOffAt()), Iso.format(c.getClosedAt()), Iso.format(c.getCreatedAt()),
				ExecutionSummary.of(execution));
	}
}
