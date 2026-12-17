package com.rhrosa.automation.publicapi;

import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

/** Área do paciente: somente leitura, aberta por link enviado ao e-mail. */
@Tag(name = "public")
@RestController
@RequestMapping("/api/v1/public/patient")
class PatientController {

	private final PatientAccessService access;
	private final PatientSessionService sessions;

	PatientController(PatientAccessService access, PatientSessionService sessions) {
		this.access = access;
		this.sessions = sessions;
	}

	@Operation(summary = "Troca o link do e-mail por uma sessão de 30 dias (cookie httpOnly)",
			description = "Uso único. Link usado ou vencido: 410.")
	@PostMapping("/session")
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, Object> exchange(@Valid @RequestBody PatientExchangeRequest body, HttpServletResponse response) {
		PatientAccessService.Exchanged exchanged = access.exchange(body.token());
		response.addHeader(HttpHeaders.SET_COOKIE, sessions.cookie(sessions.sign(exchanged.claims())).toString());
		return Map.of("ok", true, "slug", exchanged.slug());
	}

	@Operation(summary = "Próximas sessões do paciente com este psicólogo")
	@GetMapping("/sessions")
	Map<String, Object> list(@CookieValue(name = PatientSessionService.COOKIE, required = false) String token) {
		PatientClaims claims = sessions.verify(token).orElseThrow(PatientAccessService::signInAgain);
		return access.sessions(claims);
	}

	@Operation(summary = "Sai da área do paciente (remove o cookie)")
	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, Boolean> logout(HttpServletResponse response) {
		response.addHeader(HttpHeaders.SET_COOKIE, sessions.clearCookie().toString());
		return Map.of("ok", true);
	}
}
