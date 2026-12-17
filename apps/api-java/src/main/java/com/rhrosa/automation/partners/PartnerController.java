package com.rhrosa.automation.partners;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

/** Entrada pública dos pedidos de parceria; quem chama é o servidor da landing page (sem Origin). */
@Tag(name = "public")
@RestController
@RequestMapping("/api/v1/public/partner-applications")
class PartnerController {

	private final PartnerApplicationsService applications;

	PartnerController(PartnerApplicationsService applications) {
		this.applications = applications;
	}

	@Operation(summary = "Recebe um pedido de parceria",
			description = "Responde 201 também para pedido repetido (mesmo e-mail) e de robô (campo isca), sem revelar nada. Exige o cabeçalho X-Partner-Key (só o servidor da landing o conhece; 401 sem ele). Limitado por origem, por e-mail e no total (429).")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, Boolean> submit(@Valid @RequestBody PartnerApplicationRequest body, HttpServletRequest http) {
		applications.submit(body, http.getRemoteAddr());
		return Map.of("ok", true);
	}
}
