package com.rhrosa.automation.channels.whatsapp;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;

import io.swagger.v3.oas.annotations.Hidden;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Webhook único da WhatsApp Cloud API para todas as empresas (spec 4.5 e 7.10). Público: a autenticação é a
 * assinatura da Meta, conferida sobre o corpo bruto, em tempo constante.
 */
@Hidden
@RestController
@RequestMapping("/api/v1/channels/whatsapp/webhook")
class WhatsAppWebhookController {

	private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookController.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final WhatsAppProperties props;
	private final WhatsAppWebhookService webhook;

	WhatsAppWebhookController(WhatsAppProperties props, WhatsAppWebhookService webhook) {
		this.props = props;
		this.webhook = webhook;
	}

	/** Verificação feita pela Meta ao cadastrar a URL do webhook: devolve o desafio em texto puro. */
	@GetMapping
	ResponseEntity<String> verify(@RequestParam(name = "hub.mode", required = false) String mode,
			@RequestParam(name = "hub.verify_token", required = false) String token,
			@RequestParam(name = "hub.challenge", required = false) String challenge) {
		boolean ok = "subscribe".equals(mode) && challenge != null && WhatsAppWebhooks.safeEqual(token, props.verifyToken());
		if (!ok) {
			throw new AppException(ErrorCode.FORBIDDEN, "Verificação do webhook recusada", HttpStatus.FORBIDDEN, null);
		}
		return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(challenge);
	}

	/** Mensagens e status. Responde 200 logo e processa em seguida (a Meta reenvia se demorar). */
	@PostMapping
	Map<String, Object> receive(@RequestBody(required = false) byte[] raw,
			@RequestHeader(name = "X-Hub-Signature-256", required = false) String signature) {
		if (!WhatsAppWebhooks.isValidSignature(raw, signature, props.appSecret())) {
			log.warn("Webhook do WhatsApp com assinatura inválida; recusado");
			throw new AppException(ErrorCode.FORBIDDEN, "Assinatura inválida", HttpStatus.FORBIDDEN, null);
		}
		JsonNode body;
		try {
			body = JSON.readTree(raw);
		}
		catch (RuntimeException e) {
			// assinatura válida com corpo ilegível: nada a processar, e a Meta não precisa reenviar
			log.warn("Webhook do WhatsApp com corpo ilegível; ignorado");
			return Map.of("received", true);
		}
		webhook.enqueue(body);
		return Map.of("received", true);
	}
}
