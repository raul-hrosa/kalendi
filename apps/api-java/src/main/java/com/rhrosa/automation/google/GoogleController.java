package com.rhrosa.automation.google;

import java.io.IOException;
import java.util.Map;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.config.AppProperties;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;

@Tag(name = "integrations")
@RestController
@RequestMapping("/api/v1/integrations/google")
class GoogleController {

	private final GoogleConnectionService google;
	private final AppProperties app;

	GoogleController(GoogleConnectionService google, AppProperties app) {
		this.google = google;
		this.app = app;
	}

	@Operation(summary = "Estado da conexão com a conta Google (Meet automático)")
	@GetMapping("/status")
	GoogleConnectionService.Status status(@AuthenticationPrincipal AuthInfo auth) {
		return google.status(auth.tenantId());
	}

	@Operation(summary = "Começa a conexão: devolve a URL de consentimento do Google (só ADMIN)")
	@PostMapping("/connect")
	Map<String, String> connect(@AuthenticationPrincipal AuthInfo auth) {
		return Map.of("url", google.connectUrl(auth));
	}

	@Operation(summary = "Retorno do Google: grava a conexão e volta para as configurações do painel")
	@GetMapping("/callback")
	void callback(@AuthenticationPrincipal AuthInfo auth, HttpServletResponse response,
			@RequestParam(required = false) String code, @RequestParam(required = false) String state) throws IOException {
		boolean ok = google.handleCallback(auth, code, state);
		String origin = app.webOrigin().toString().replaceAll("/+$", "");
		response.sendRedirect(origin + "/painel/settings?google=" + (ok ? "conectado" : "erro"));
	}

	@Operation(summary = "Desconecta a conta Google (só ADMIN); eventos já criados ficam")
	@DeleteMapping
	Map<String, Boolean> disconnect(@AuthenticationPrincipal AuthInfo auth) {
		google.disconnect(auth);
		return Map.of("ok", true);
	}
}
