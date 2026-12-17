package com.rhrosa.automation.automation;

import java.util.UUID;

import com.rhrosa.automation.messaging.ChannelInput;

/**
 * Uma mensagem que chegou por um canal. {@code from}: telefone do contato, como o canal entrega (E.164).
 * {@code externalId}: id no provedor (wamid), que torna o recebimento idempotente.
 */
public record InboundMessage(UUID channelAccountId, String from, ChannelInput input, String externalId) {
}
