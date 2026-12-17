package com.rhrosa.automation.automation;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.common.error.FieldErrors;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "automation")
@RestController
@RequestMapping("/api/v1")
class AutomationPanelController {

	private static final int DEFAULT_LIMIT = 20;
	private static final int MAX_LIMIT = 100;

	private final AutomationPanelService automation;

	AutomationPanelController(AutomationPanelService automation) {
		this.automation = automation;
	}

	@Operation(summary = "Execuções do fluxo (depuração)",
			description = "Mais recentes primeiro, com contexto e mudanças de etapa.")
	@GetMapping("/automation/executions")
	Map<String, List<ExecutionDetail>> executions(@RequestParam(required = false) String conversationId,
			@RequestParam(required = false) String limit) {
		FieldErrors errors = new FieldErrors();
		UUID conversation = null;
		if (conversationId != null) {
			try {
				conversation = UUID.fromString(conversationId);
			}
			catch (IllegalArgumentException e) {
				errors.add("conversationId", "Identificador inválido");
			}
		}
		int size = DEFAULT_LIMIT;
		if (limit != null) {
			try {
				size = Integer.parseInt(limit);
				if (size < 1 || size > MAX_LIMIT) {
					errors.add("limit", "Use de 1 a " + MAX_LIMIT);
				}
			}
			catch (NumberFormatException e) {
				errors.add("limit", "Use um número inteiro");
			}
		}
		errors.throwIfAny();
		return Map.of("items", automation.executions(conversation, size));
	}

	@Operation(summary = "Módulos da empresa (só leitura)",
			description = "Ligar e desligar é feito pela operação (console).")
	@GetMapping("/modules")
	Map<String, List<ModuleView>> modules() {
		return Map.of("items", automation.modules());
	}
}
