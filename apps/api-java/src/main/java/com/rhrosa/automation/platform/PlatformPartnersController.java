package com.rhrosa.automation.platform;

import java.util.Map;
import java.util.Set;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.partners.PartnerApplicationsService;
import com.rhrosa.automation.partners.PartnerStatus;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/** Pedidos de parceria vindos da landing: só a equipe da plataforma (a autenticação barra os demais). */
@Tag(name = "platform")
@RestController
@RequestMapping("/api/v1/platform/partner-applications")
class PlatformPartnersController {

	private final PartnerApplicationsService applications;

	PlatformPartnersController(PartnerApplicationsService applications) {
		this.applications = applications;
	}

	@Operation(summary = "Pedidos de parceria, mais recentes primeiro, com a contagem por situação",
			description = "status (NEW, CONTACTED, APPROVED, REJECTED) filtra a lista; a contagem é sempre do total.")
	@GetMapping
	Map<String, Object> list(@RequestParam(required = false) String status) {
		return applications.list(parseStatus(status, "status"));
	}

	@Operation(summary = "Muda a situação de um pedido", description = "Corpo: {\"status\": \"CONTACTED\"}. Fica na auditoria.")
	@PatchMapping("/{id}")
	Map<String, Object> changeStatus(@PathVariable String id, @RequestBody JsonNode body,
			@AuthenticationPrincipal AuthInfo me, HttpServletRequest request) {
		FieldErrors errors = new FieldErrors();
		PlatformInputs.rejectUnknown(body, Set.of("status"), errors);
		PartnerStatus next = body.hasNonNull("status") && body.get("status").isString()
				? parseStatus(body.get("status").asString(), "status") : null;
		if (next == null && errors.isEmpty()) {
			errors.add("status", "Informe a situação");
		}
		errors.throwIfAny();
		return applications.changeStatus(id, next, me.userId(), request.getRemoteAddr());
	}

	private static PartnerStatus parseStatus(String value, String path) {
		if (value == null) {
			return null;
		}
		try {
			return PartnerStatus.valueOf(value);
		}
		catch (IllegalArgumentException e) {
			throw new FieldErrors().add(path, "Situação inválida").throwNow();
		}
	}
}
