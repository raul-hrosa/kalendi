package com.rhrosa.automation.conversations;

import java.util.UUID;

import com.rhrosa.automation.common.time.Iso;

/** O estado da conversa depois de uma ação (assumir, devolver, encerrar, enviar). */
public record ConversationState(UUID id, ConversationStatus status, ConversationMode mode, UserRef assignedUser,
		String handedOffAt, String closedAt) {

	public static ConversationState of(Conversation c) {
		return new ConversationState(c.getId(), c.getStatus(), c.getMode(), UserRef.of(c.getAssignedUser()),
				Iso.format(c.getHandedOffAt()), Iso.format(c.getClosedAt()));
	}
}
