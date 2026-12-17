package com.rhrosa.automation.invites;

import java.util.Map;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@Tag(name = "auth")
@RestController
@RequestMapping("/api/v1/auth/forgot-password")
class PasswordResetController {

	private final PasswordResetService reset;

	PasswordResetController(PasswordResetService reset) {
		this.reset = reset;
	}

	@Operation(summary = "Pede o link de redefinição de senha por e-mail",
			description = "Sempre 200 com a mesma resposta, exista a conta ou não (e mesmo acima do limite). Se houver "
					+ "conta ativa, o link chega por e-mail e vale por 1 hora.")
	@PostMapping
	Map<String, Boolean> forgot(@Valid @RequestBody ForgotPasswordRequest body, HttpServletRequest request) {
		reset.request(body.email(), request.getRemoteAddr());
		return Map.of("ok", true);
	}
}
