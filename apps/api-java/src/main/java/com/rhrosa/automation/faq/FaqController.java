package com.rhrosa.automation.faq;

import java.util.List;
import java.util.Map;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.common.web.IdPath;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import tools.jackson.databind.JsonNode;

@Tag(name = "faq")
@RestController
@RequestMapping("/api/v1/faq")
class FaqController {

	private final FaqService faq;

	FaqController(FaqService faq) {
		this.faq = faq;
	}

	@Operation(summary = "Perguntas frequentes, na ordem do bot")
	@GetMapping
	Map<String, List<FaqView>> list() {
		return Map.of("items", faq.list());
	}

	@Operation(summary = "Cria pergunta (título até 24 caracteres)")
	@PostMapping
	FaqView create(@Valid @RequestBody CreateFaqRequest body) {
		return faq.create(body);
	}

	@Operation(summary = "Atualiza, ativa ou desativa", description = "Nas automáticas (AUTO_*), só active, sortOrder e keywords.")
	@PatchMapping("/{id}")
	FaqView update(@PathVariable String id, @RequestBody JsonNode body) {
		return faq.update(IdPath.parse(id), body);
	}

	@Operation(summary = "Remove pergunta", description = "Automáticas não podem ser removidas (409 CONFLICT): desative-as.")
	@DeleteMapping("/{id}")
	Map<String, Boolean> remove(@PathVariable String id, @AuthenticationPrincipal AuthInfo auth) {
		return faq.remove(auth, IdPath.parse(id));
	}
}
