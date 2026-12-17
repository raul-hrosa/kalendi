package com.rhrosa.automation.simulator;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.web.QueryParams;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import tools.jackson.databind.JsonNode;

/** Simulador de WhatsApp: sem login do painel; a sessão do visitante tem token próprio. */
@Tag(name = "simulator")
@RestController
@RequestMapping("/api/v1/simulator")
class SimulatorController {

	private final SimulatorService simulator;

	SimulatorController(SimulatorService simulator) {
		this.simulator = simulator;
	}

	@Operation(summary = "Nome da empresa e se o simulador pede código de acesso")
	@GetMapping("/{tenantSlug}")
	Map<String, Object> info(@PathVariable String tenantSlug) {
		return simulator.info(tenantSlug);
	}

	@Operation(summary = "Começa uma sessão de conversa", description = "Devolve o token da sessão do visitante.")
	@PostMapping("/{tenantSlug}/sessions")
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, Object> createSession(@PathVariable String tenantSlug,
			@Valid @RequestBody CreateSimulatorSessionRequest body, HttpServletRequest http) {
		return simulator.createSession(tenantSlug, body, http.getRemoteAddr());
	}

	@Operation(summary = "Envia uma mensagem (texto ou escolha de botão/lista)")
	@PostMapping("/session/messages")
	@ResponseStatus(HttpStatus.ACCEPTED)
	Map<String, UUID> send(@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestBody JsonNode body, HttpServletRequest http) {
		SimulatorSession session = simulator.authenticate(authorization);
		return simulator.send(session, SimulatorInputs.parse(body), http.getRemoteAddr());
	}

	@Operation(summary = "Mensagens da conversa", description = "Com {@code after}, só o que veio depois dessa mensagem.")
	@GetMapping("/session/messages")
	Map<String, Object> messages(@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestParam(required = false) String after) {
		SimulatorSession session = simulator.authenticate(authorization);
		FieldErrors errors = new FieldErrors();
		UUID cursor = QueryParams.optionalUuid("after", after, errors);
		errors.throwIfAny();
		return simulator.messages(session, cursor);
	}

	@Operation(summary = "Reinicia a conversa", description = "Encerra a conversa aberta; a próxima mensagem abre outra.")
	@PostMapping("/session/restart")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void restart(@RequestHeader(value = "Authorization", required = false) String authorization) {
		simulator.restart(simulator.authenticate(authorization));
	}
}
