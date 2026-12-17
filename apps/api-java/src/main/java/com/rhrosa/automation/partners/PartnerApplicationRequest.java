package com.rhrosa.automation.partners;

import com.rhrosa.automation.common.validation.Normalize;
import com.rhrosa.automation.common.validation.PersonName;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Candidatura do formulário "Seja parceiro" da landing (o servidor da landing repassa; ver lib/parceria.ts lá).
 * {@code website} é o campo isca: pessoas não o veem, robôs o preenchem.
 */
public record PartnerApplicationRequest(
		@NotNull(message = "Informe o nome") @PersonName(max = 120) String name,
		@NotNull(message = "Informe o e-mail") @Pattern(regexp = Normalize.EMAIL_REGEX,
				message = Normalize.EMAIL_MESSAGE) String email,
		@NotNull(message = "Informe o WhatsApp") @Pattern(regexp = "^\\d{10,11}$",
				message = "Informe o WhatsApp com DDD, só números") String phone,
		@NotNull(message = "Informe o CRP") @Pattern(regexp = "^\\d{2}/\\d{4,6}$",
				message = "Informe o CRP no formato 06/123456") String crp,
		@NotNull(message = "Informe o tempo de atuação") @Pattern(regexp = "^(ate-2|2-a-5|mais-de-5)$",
				message = "Escolha uma das opções") String experience,
		@NotNull(message = "Informe como atende") @Pattern(regexp = "^(online|presencial|online-e-presencial)$",
				message = "Escolha uma das opções") String format,
		@Size(max = 1000, message = "Use até 1000 caracteres") String challenge,
		@Size(max = 40) String source, @Size(max = 200) String website) {

	public PartnerApplicationRequest {
		name = Normalize.person(name);
		email = Normalize.email(email);
		challenge = Normalize.blankToNull(challenge);
		source = source == null || source.isBlank() ? "landing" : source.trim();
	}
}
