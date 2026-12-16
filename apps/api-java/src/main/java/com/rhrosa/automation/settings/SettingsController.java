package com.rhrosa.automation.settings;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.auth.AuthInfo;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

@Tag(name = "settings")
@RestController
@RequestMapping("/api/v1/settings")
class SettingsController {

	private final SettingsService settings;

	SettingsController(SettingsService settings) {
		this.settings = settings;
	}

	@Operation(summary = "Configurações da empresa (Tenant + TenantSettings)")
	@GetMapping
	SettingsView get() {
		return settings.get();
	}

	@Operation(summary = "Atualiza nome, horários, parâmetros da agenda e textos do bot",
			description = "Parcial; `messages` muda só os textos enviados. Registrado na auditoria.")
	@PatchMapping
	SettingsView update(@RequestBody JsonNode body, @AuthenticationPrincipal AuthInfo auth,
			HttpServletRequest request) {
		return settings.update(auth, body, request.getRemoteAddr());
	}
}
