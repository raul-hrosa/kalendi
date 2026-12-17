package com.rhrosa.automation.services;

import com.rhrosa.automation.auth.AuthInfo;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.common.web.IdPath;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import tools.jackson.databind.JsonNode;

@Tag(name = "services")
@RestController
@RequestMapping("/api/v1/services")
class ServicesController {

	private final ServicesService services;

	ServicesController(ServicesService services) {
		this.services = services;
	}

	@Operation(summary = "Lista de serviços (ativos e inativos), na ordem do bot")
	@GetMapping
	Map<String, List<ServiceView>> list() {
		return Map.of("items", services.list());
	}

	@Operation(summary = "Cria serviço",
			description = "Nome até 24 caracteres, descrição até 72, duração de 5 a 480 minutos.")
	@PostMapping
	ServiceView create(@Valid @RequestBody CreateServiceRequest body) {
		return services.create(body);
	}

	@Operation(summary = "Atualiza serviço (inclui ativar e desativar)")
	@PatchMapping("/{id}")
	ServiceView update(@PathVariable String id, @RequestBody JsonNode body, @AuthenticationPrincipal AuthInfo auth) {
		return services.update(IdPath.parse(id), body, auth);
	}
}
