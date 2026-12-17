package com.rhrosa.automation.channels.whatsapp;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.rhrosa.automation.channels.ChannelSecrets;
import com.rhrosa.automation.config.AppProperties;
import com.rhrosa.automation.conversations.ChannelType;
import com.rhrosa.automation.engine.Outbound;
import com.rhrosa.automation.messaging.ChannelAdapter;
import com.rhrosa.automation.messaging.ChannelSendException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Envio pela WhatsApp Cloud API (spec 4.5): {@code POST /{phone_number_id}/messages}. */
@Component
class WhatsAppCloudChannel implements ChannelAdapter {

	private static final Duration TIMEOUT = Duration.ofSeconds(10);
	/** Códigos da Meta que indicam falha temporária mesmo com HTTP 4xx (limites de taxa e indisponibilidade). */
	private static final Set<Integer> RETRYABLE_META_CODES = Set.of(4, 80007, 130429, 131000, 131016, 131056, 133004);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final WhatsAppProperties props;
	private final AppProperties app;
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

	WhatsAppCloudChannel(WhatsAppProperties props, AppProperties app) {
		this.props = props;
		this.app = app;
	}

	@Override
	public ChannelType type() {
		return ChannelType.WHATSAPP_CLOUD;
	}

	@Override
	public SendResult send(Target target, Outbound content) throws ChannelSendException {
		Map<String, Object> config = target.channelConfig() == null ? Map.of() : target.channelConfig();
		String phoneNumberId = config.get("phoneNumberId") instanceof String id && !id.isEmpty() ? id
				: target.channelExternalId();
		String token = accessToken(config.get("accessTokenEnc") instanceof String sealed ? sealed : null);
		// o contato é gravado como "+<wa_id>"; a Meta espera só os dígitos
		String to = target.contactPhone().startsWith("+") ? target.contactPhone().substring(1) : target.contactPhone();
		HttpResponse<String> response;
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(props.graphUrl() + "/" + props.apiVersion() + "/" + phoneNumberId + "/messages"))
					.timeout(TIMEOUT).header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(WhatsAppPayload.toMessage(to, content))))
					.build();
			response = http.send(request, HttpResponse.BodyHandlers.ofString());
		}
		catch (IOException e) {
			// rede, DNS ou tempo esgotado: vale tentar de novo
			throw new ChannelSendException("WhatsApp indisponível (" + e.getClass().getSimpleName() + ")", true);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new ChannelSendException("Envio ao WhatsApp interrompido", true);
		}
		JsonNode body = parse(response.body());
		if (response.statusCode() / 100 != 2) {
			throw failure(response.statusCode(), body, token);
		}
		JsonNode wamid = body.path("messages").path(0).path("id");
		if (!wamid.isString() || wamid.asString().isEmpty()) {
			throw new ChannelSendException("WhatsApp não devolveu o id da mensagem", false);
		}
		return new SendResult(wamid.asString());
	}

	/**
	 * Token do número: o do canal (criptografado). Fora de produção, sem token gravado, usa {@code WHATSAPP_ACCESS_TOKEN}
	 * (número de teste da Meta).
	 */
	private String accessToken(String sealed) throws ChannelSendException {
		if (sealed != null && !sealed.isEmpty()) {
			if (props.secretsKey() == null) {
				throw new ChannelSendException("CHANNEL_SECRETS_KEY não configurada", false);
			}
			try {
				return ChannelSecrets.decrypt(sealed, props.secretsKey());
			}
			catch (IllegalArgumentException e) {
				throw new ChannelSendException("Token do canal não pôde ser descriptografado", false);
			}
		}
		if (!app.production() && props.accessToken() != null) {
			return props.accessToken();
		}
		throw new ChannelSendException("Canal WhatsApp sem token de acesso", false);
	}

	private static JsonNode parse(String body) {
		try {
			return JSON.readTree(body == null || body.isBlank() ? "{}" : body);
		}
		catch (RuntimeException e) {
			return JSON.createObjectNode();
		}
	}

	private static ChannelSendException failure(int status, JsonNode body, String token) {
		JsonNode error = body.path("error");
		Integer code = error.path("code").isNumber() ? error.path("code").asInt() : null;
		boolean retryable = status == 429 || status >= 500 || (code != null && RETRYABLE_META_CODES.contains(code));
		// a mensagem da Meta não costuma trazer o token, mas não arriscamos: ele nunca vai ao log
		String detail = error.path("message").asString("sem detalhe").replace(token, "***");
		detail = detail.length() > 300 ? detail.substring(0, 300) : detail;
		String trace = error.path("fbtrace_id").isString() ? " fbtrace_id=" + error.path("fbtrace_id").asString() : "";
		return new ChannelSendException("WhatsApp recusou o envio (HTTP " + status + ", código "
				+ (code == null ? "?" : code) + "): " + detail + trace, retryable);
	}
}
