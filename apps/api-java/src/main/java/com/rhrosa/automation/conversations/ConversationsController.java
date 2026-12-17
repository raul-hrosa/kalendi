package com.rhrosa.automation.conversations;

import java.util.Map;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.web.IdPath;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import tools.jackson.databind.JsonNode;

@Tag(name = "conversations")
@RestController
@RequestMapping("/api/v1/conversations")
class ConversationsController {

	private final ConversationsService conversations;

	ConversationsController(ConversationsService conversations) {
		this.conversations = conversations;
	}

	@Operation(summary = "Lista de conversas",
			description = "Filtros: status e mode. Mais recentes primeiro, paginação por cursor.")
	@GetMapping
	Map<String, Object> list(@RequestParam(required = false) String status, @RequestParam(required = false) String mode,
			@RequestParam(required = false) String cursor, @RequestParam(required = false) String limit) {
		FieldErrors errors = new FieldErrors();
		ConversationStatus statusFilter = Query.enumValue("status", status, ConversationStatus.class, errors);
		ConversationMode modeFilter = Query.enumValue("mode", mode, ConversationMode.class, errors);
		UUID after = Query.uuid("cursor", cursor, errors);
		int size = Query.integer("limit", limit, 1, ConversationsService.MAX_PAGE, ConversationsService.DEFAULT_PAGE,
				errors);
		errors.throwIfAny();
		return conversations.list(statusFilter, modeFilter, after, size);
	}

	@Operation(summary = "Contadores para o selo da barra lateral")
	@GetMapping("/summary")
	ConversationSummary summary() {
		return conversations.summary();
	}

	@Operation(summary = "Detalhe da conversa", description = "Inclui a janela de 24h do WhatsApp e os agendamentos do contato.")
	@GetMapping("/{id}")
	ConversationDetail detail(@PathVariable String id) {
		return conversations.detail(IdPath.parse(id));
	}

	@Operation(summary = "Mensagens da conversa",
			description = "Sem after, as últimas mensagens; com after, só as posteriores (polling).")
	@GetMapping("/{id}/messages")
	Map<String, Object> messages(@PathVariable String id, @RequestParam(required = false) String after,
			@RequestParam(required = false) String limit) {
		FieldErrors errors = new FieldErrors();
		UUID afterId = Query.uuid("after", after, errors);
		int size = Query.integer("limit", limit, 1, ConversationsService.MAX_MESSAGES,
				ConversationsService.DEFAULT_MESSAGES, errors);
		errors.throwIfAny();
		return conversations.messages(IdPath.parse(id), afterId, size);
	}

	@Operation(summary = "Atendente envia uma mensagem",
			description = "Em modo BOT, assume a conversa antes. WhatsApp fora da janela de 24h: 409 WINDOW_CLOSED.")
	@PostMapping("/{id}/messages")
	SendMessageResponse send(@PathVariable String id, @Valid @RequestBody SendMessageRequest body,
			@AuthenticationPrincipal AuthInfo auth) {
		return conversations.send(IdPath.parse(id), body.text(), auth);
	}

	@Operation(summary = "Assume a conversa (HUMAN) ou devolve ao bot (BOT)")
	@PatchMapping("/{id}/mode")
	ConversationState setMode(@PathVariable String id, @RequestBody JsonNode body,
			@AuthenticationPrincipal AuthInfo auth) {
		FieldErrors errors = new FieldErrors();
		JsonNode raw = body == null ? null : body.get("mode");
		ConversationMode mode = raw == null || !raw.isString() ? null
				: Query.enumValue("mode", raw.asString(), ConversationMode.class, errors);
		if (mode == null && errors.isEmpty()) {
			errors.add("mode", "Informe BOT ou HUMAN");
		}
		errors.throwIfAny();
		return conversations.setMode(IdPath.parse(id), mode, auth);
	}

	@Operation(summary = "Encerra a conversa")
	@PatchMapping("/{id}/close")
	ConversationState close(@PathVariable String id, @AuthenticationPrincipal AuthInfo auth) {
		return conversations.close(IdPath.parse(id), auth);
	}
}
