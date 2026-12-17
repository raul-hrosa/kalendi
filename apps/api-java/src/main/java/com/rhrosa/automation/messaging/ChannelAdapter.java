package com.rhrosa.automation.messaging;

import java.util.Map;
import java.util.UUID;

import com.rhrosa.automation.conversations.ChannelType;
import com.rhrosa.automation.engine.Outbound;

/** Contrato de canal (spec 4.2): cada canal registra um adaptador que sabe enviar. */
public interface ChannelAdapter {

	/** Destino de um envio: o suficiente para qualquer canal falar com o contato. */
	record Target(UUID tenantId, UUID conversationId, UUID channelAccountId, String channelExternalId,
			Map<String, Object> channelConfig, String contactPhone) {
	}

	/** {@code externalId}: id no provedor (wamid no WhatsApp), quando houver. */
	record SendResult(String externalId) {

		public static SendResult none() {
			return new SendResult(null);
		}
	}

	ChannelType type();

	SendResult send(Target target, Outbound content) throws ChannelSendException;
}
