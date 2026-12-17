package com.rhrosa.automation.conversations;

import java.util.Map;
import java.util.UUID;

import com.rhrosa.automation.common.time.Iso;

/** Mensagem como a API devolve. {@code seq} vai como texto (no NestJS é BigInt). */
public record MessageView(UUID id, String seq, MessageDirection direction, SenderType senderType, UserRef senderUser,
		MessageType messageType, String content, Map<String, Object> payload, DeliveryStatus deliveryStatus,
		String createdAt) {

	public static MessageView of(Message m) {
		return new MessageView(m.getId(), String.valueOf(m.getSeq()), m.getDirection(), m.getSenderType(),
				UserRef.of(m.getSenderUser()), m.getMessageType(), m.getContent(), m.getPayload(),
				m.getDeliveryStatus(), Iso.format(m.getCreatedAt()));
	}
}
