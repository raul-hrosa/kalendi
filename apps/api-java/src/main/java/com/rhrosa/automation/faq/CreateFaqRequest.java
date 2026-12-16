package com.rhrosa.automation.faq;

import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Título até 24 caracteres (item de lista do WhatsApp), resposta até 1024 (corpo da mensagem). */
public record CreateFaqRequest(
		@NotBlank(message = "Informe o título") @Size(max = 24, message = "Use no máximo 24 caracteres") String title,
		@NotBlank(message = "Informe a resposta") @Size(max = 1024, message = "Use no máximo 1024 caracteres") String answer,
		@Size(max = 30) List<@NotBlank @Size(max = 50) String> keywords, Boolean active,
		@Min(0) @Max(10_000) Integer sortOrder) {

	public CreateFaqRequest {
		title = title == null ? null : title.trim();
		answer = answer == null ? null : answer.trim();
		keywords = keywords == null ? List.of()
				: keywords.stream().map(k -> k == null ? null : k.trim()).toList();
		active = active == null ? Boolean.TRUE : active;
	}
}
