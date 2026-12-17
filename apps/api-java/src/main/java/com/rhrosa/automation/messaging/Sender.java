package com.rhrosa.automation.messaging;

import java.util.UUID;

import com.rhrosa.automation.conversations.SenderType;

/** Quem fala numa mensagem de saída: o bot, um atendente, ou o sistema (avisos que só o painel mostra). */
public record Sender(SenderType type, UUID userId) {

	public static final Sender BOT = new Sender(SenderType.BOT, null);

	public static Sender human(UUID userId) {
		return new Sender(SenderType.HUMAN, userId);
	}

	public static Sender system(UUID userId) {
		return new Sender(SenderType.SYSTEM, userId);
	}
}
