package com.rhrosa.automation.channels.whatsapp;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.rhrosa.automation.conversations.DeliveryStatus;
import com.rhrosa.automation.messaging.ChannelInput;

import tools.jackson.databind.JsonNode;

/**
 * Leitura do webhook da WhatsApp Cloud API (spec 4.5). Funções puras: o serviço decide o que fazer com cada
 * evento. Campos desconhecidos são ignorados, porque a Meta acrescenta coisas.
 */
final class WhatsAppWebhooks {

	sealed interface Event permits Inbound, Status {
		String phoneNumberId();

		String wamid();
	}

	/** {@code from}: "+&lt;wa_id&gt;". */
	record Inbound(String phoneNumberId, String from, String wamid, ChannelInput input) implements Event {
	}

	/** {@code errors}: "código: título", só para o log. */
	record Status(String phoneNumberId, String wamid, DeliveryStatus status, Instant at, List<String> errors)
			implements Event {
	}

	private static final Set<String> MEDIA_TYPES = Set.of("audio", "image", "document", "video", "sticker");
	/** Sem mídia para baixar, mas o bot também não entende: recebem o aviso de mídia. */
	private static final Set<String> OTHER_UNSUPPORTED = Set.of("location", "contacts", "unsupported");
	private static final Map<String, DeliveryStatus> STATUS = Map.of("sent", DeliveryStatus.SENT, "delivered",
			DeliveryStatus.DELIVERED, "read", DeliveryStatus.READ, "failed", DeliveryStatus.FAILED);
	private static final String SIGNATURE_PREFIX = "sha256=";

	private WhatsAppWebhooks() {
	}

	/** Confere {@code X-Hub-Signature-256}: HMAC-SHA256 do corpo bruto com o segredo do app, em tempo constante. */
	static boolean isValidSignature(byte[] rawBody, String header, String appSecret) {
		if (rawBody == null || header == null || appSecret == null || appSecret.isEmpty()
				|| !header.startsWith(SIGNATURE_PREFIX)) {
			return false;
		}
		byte[] received;
		try {
			received = HexFormat.of().parseHex(header.substring(SIGNATURE_PREFIX.length()));
		}
		catch (IllegalArgumentException e) {
			return false;
		}
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return MessageDigest.isEqual(received, mac.doFinal(rawBody));
		}
		catch (java.security.GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Comparação de textos em tempo constante (verify token). */
	static boolean safeEqual(String a, String b) {
		return a != null && b != null
				&& MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
	}

	/** Converte uma mensagem recebida em entrada de canal. {@code null}: ignorar (reação, texto vazio). */
	static ChannelInput toChannelInput(JsonNode message) {
		String type = text(message, "type");
		if (type == null) {
			return null;
		}
		if (type.equals("text")) {
			String body = trimmed(message.path("text").path("body"));
			return body == null ? null : new ChannelInput.Text(body);
		}
		if (type.equals("interactive")) {
			JsonNode interactive = message.path("interactive");
			JsonNode reply = interactive.has("button_reply") ? interactive.get("button_reply") : interactive.path("list_reply");
			String id = text(reply, "id");
			if (id == null || id.isEmpty()) {
				return null;
			}
			String title = text(reply, "title");
			return new ChannelInput.Option(id, title != null ? title : id);
		}
		if (type.equals("button")) {
			// botão de resposta rápida de template: chega como texto
			JsonNode button = message.path("button");
			String body = trimmed(button.has("text") ? button.get("text") : button.path("payload"));
			return body == null ? null : new ChannelInput.Text(body);
		}
		if (MEDIA_TYPES.contains(type)) {
			JsonNode media = message.path(type);
			String id = text(media, "id");
			return new ChannelInput.Media(type, id != null ? id : orEmpty(text(message, "id")), text(media, "caption"));
		}
		if (OTHER_UNSUPPORTED.contains(type)) {
			return new ChannelInput.Media(type, orEmpty(text(message, "id")), null);
		}
		return null;
	}

	/** Eventos do corpo do webhook, na ordem em que vieram. */
	static List<Event> parse(JsonNode payload) {
		List<Event> events = new ArrayList<>();
		if (payload == null || !"whatsapp_business_account".equals(text(payload, "object"))) {
			return events;
		}
		for (JsonNode entry : payload.path("entry")) {
			for (JsonNode change : entry.path("changes")) {
				if (!"messages".equals(text(change, "field"))) {
					continue;
				}
				JsonNode value = change.path("value");
				String phoneNumberId = text(value.path("metadata"), "phone_number_id");
				if (phoneNumberId == null || phoneNumberId.isEmpty()) {
					continue;
				}
				for (JsonNode message : value.path("messages")) {
					ChannelInput input = toChannelInput(message);
					String id = text(message, "id");
					String from = text(message, "from");
					if (input != null && id != null && !id.isEmpty() && from != null && !from.isEmpty()) {
						events.add(new Inbound(phoneNumberId, "+" + from, id, input));
					}
				}
				for (JsonNode status : value.path("statuses")) {
					DeliveryStatus mapped = STATUS.get(text(status, "status"));
					String id = text(status, "id");
					if (mapped != null && id != null && !id.isEmpty()) {
						events.add(new Status(phoneNumberId, id, mapped, instantOf(text(status, "timestamp")), errorsOf(status)));
					}
				}
			}
		}
		return events;
	}

	private static List<String> errorsOf(JsonNode status) {
		List<String> out = new ArrayList<>();
		for (JsonNode error : status.path("errors")) {
			out.add(error.path("code").asString("?") + ": " + error.path("title").asString(""));
		}
		return out;
	}

	private static Instant instantOf(String seconds) {
		try {
			long value = Long.parseLong(seconds == null ? "" : seconds);
			return value > 0 ? Instant.ofEpochSecond(value) : Instant.now();
		}
		catch (NumberFormatException e) {
			return Instant.now();
		}
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node == null ? null : node.get(field);
		return value != null && value.isString() ? value.asString() : null;
	}

	private static String trimmed(JsonNode node) {
		if (node == null || !node.isString()) {
			return null;
		}
		String value = node.asString().trim();
		return value.isEmpty() ? null : value;
	}

	private static String orEmpty(String value) {
		return value == null ? "" : value;
	}
}
