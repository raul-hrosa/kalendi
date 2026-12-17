package com.rhrosa.automation.simulator;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Quem começa a conversar no simulador. O telefone é opcional: sem ele, o simulador inventa um. */
record CreateSimulatorSessionRequest(
		@NotBlank(message = "Informe o nome") @Size(max = 80, message = "Use no máximo 80 caracteres") String name,
		@Size(max = 30, message = "Use no máximo 30 caracteres") String phone,
		@Size(max = 100, message = "Use no máximo 100 caracteres") String accessCode) {

	CreateSimulatorSessionRequest {
		name = name == null ? null : name.trim();
		phone = phone == null ? null : phone.trim();
	}
}
