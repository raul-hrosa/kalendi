package com.rhrosa.automation.platform;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.auth.AuthInfo;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/** Planos e complementos: só a equipe da plataforma (a autenticação barra os demais). */
@Tag(name = "platform")
@RestController
@RequestMapping("/api/v1/platform/catalog")
class PlatformCatalogController {

	private final PlatformCatalogService catalog;

	PlatformCatalogController(PlatformCatalogService catalog) {
		this.catalog = catalog;
	}

	private static Actor actor(AuthInfo me, HttpServletRequest request) {
		return new Actor(me.userId(), request.getRemoteAddr());
	}

	@Operation(summary = "Planos, complementos e os recursos que cada um pode liberar")
	@GetMapping
	Map<String, Object> get() {
		return catalog.catalog();
	}

	@Operation(summary = "Cria um plano", description = "Chave repetida: 409. Complemento inexistente ou recurso inválido: 400.")
	@PostMapping("/plans")
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, Object> createPlan(@RequestBody JsonNode body, @AuthenticationPrincipal AuthInfo me,
			HttpServletRequest request) {
		return catalog.createPlan(CatalogInputs.parse(body, true, true), actor(me, request));
	}

	@Operation(summary = "Edita um plano",
			description = "Campo ausente não muda; lista enviada (addonKeys, features) substitui a atual. O preço só vale para novas contratações.")
	@PatchMapping("/plans/{key}")
	Map<String, Object> updatePlan(@PathVariable String key, @RequestBody JsonNode body,
			@AuthenticationPrincipal AuthInfo me, HttpServletRequest request) {
		return catalog.updatePlan(key, CatalogInputs.parse(body, false, true), actor(me, request));
	}

	@Operation(summary = "Cria um complemento")
	@PostMapping("/addons")
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, Object> createAddon(@RequestBody JsonNode body, @AuthenticationPrincipal AuthInfo me,
			HttpServletRequest request) {
		return catalog.createAddon(CatalogInputs.parse(body, true, false), actor(me, request));
	}

	@Operation(summary = "Edita um complemento")
	@PatchMapping("/addons/{key}")
	Map<String, Object> updateAddon(@PathVariable String key, @RequestBody JsonNode body,
			@AuthenticationPrincipal AuthInfo me, HttpServletRequest request) {
		return catalog.updateAddon(key, CatalogInputs.parse(body, false, false), actor(me, request));
	}
}
