package com.rhrosa.automation.platform;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.common.web.IdPath;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Histórico da assinatura de uma empresa: só a equipe da plataforma (a autenticação barra os demais). */
@Tag(name = "platform")
@RestController
@RequestMapping("/api/v1/platform/tenants/{id}/subscription-history")
class PlatformSubscriptionController {

	private final PlatformSubscriptionService service;

	PlatformSubscriptionController(PlatformSubscriptionService service) {
		this.service = service;
	}

	@Operation(summary = "Fatos da assinatura (plano trocado, complementos, pagamentos, cancelamento), do mais novo ao mais antigo")
	@GetMapping
	List<Map<String, Object>> get(@PathVariable String id) {
		return service.history(IdPath.parse(id));
	}
}
