package com.rhrosa.automation.conversations;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Texto livre do atendente: aparado, de 1 a 1024 caracteres. */
public record SendMessageRequest(@NotNull(message = "Escreva a mensagem") @Size(min = 1, max = 1024,
		message = "Escreva de 1 a 1024 caracteres") String text) {

	public SendMessageRequest {
		text = text == null ? null : text.trim();
	}
}
