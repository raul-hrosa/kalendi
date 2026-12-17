package com.rhrosa.automation.channels.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;

import com.rhrosa.automation.conversations.DeliveryStatus;
import com.rhrosa.automation.messaging.ChannelInput;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class WhatsAppWebhooksTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static JsonNode json(String text) {
		return JSON.readTree(text);
	}

	@Test
	void convertsTextButtonListTemplateAndMedia() {
		assertThat(WhatsAppWebhooks.toChannelInput(json("{\"type\":\"text\",\"text\":{\"body\":\" oi \"}}")))
				.isEqualTo(new ChannelInput.Text("oi"));
		assertThat(WhatsAppWebhooks.toChannelInput(json("{\"type\":\"interactive\",\"interactive\":{\"type\":\"button_reply\","
				+ "\"button_reply\":{\"id\":\"b1\",\"title\":\"Sim\"}}}"))).isEqualTo(new ChannelInput.Option("b1", "Sim"));
		assertThat(WhatsAppWebhooks.toChannelInput(json("{\"type\":\"interactive\",\"interactive\":{\"type\":\"list_reply\","
				+ "\"list_reply\":{\"id\":\"l1\",\"title\":\"Item\"}}}"))).isEqualTo(new ChannelInput.Option("l1", "Item"));
		assertThat(WhatsAppWebhooks.toChannelInput(json("{\"type\":\"button\",\"button\":{\"text\":\"Menu\",\"payload\":\"MENU\"}}")))
				.isEqualTo(new ChannelInput.Text("Menu"));
		assertThat(WhatsAppWebhooks.toChannelInput(json("{\"id\":\"w\",\"type\":\"image\",\"image\":{\"id\":\"img1\",\"caption\":\"olha\"}}")))
				.isEqualTo(new ChannelInput.Media("image", "img1", "olha"));
		assertThat(WhatsAppWebhooks.toChannelInput(json("{\"id\":\"w2\",\"type\":\"location\"}")))
				.isEqualTo(new ChannelInput.Media("location", "w2", null));
	}

	@Test
	void ignoresReactionsEmptyTextAndAnInteractiveWithoutId() {
		assertThat(WhatsAppWebhooks.toChannelInput(json("{\"type\":\"reaction\",\"reaction\":{\"emoji\":\"x\"}}"))).isNull();
		assertThat(WhatsAppWebhooks.toChannelInput(json("{\"type\":\"text\",\"text\":{\"body\":\"   \"}}"))).isNull();
		assertThat(WhatsAppWebhooks.toChannelInput(json("{\"type\":\"interactive\",\"interactive\":{\"type\":\"button_reply\"}}"))).isNull();
	}

	@Test
	void extractsMessagesAndStatusesInOrderFromTheEnvelope() {
		List<WhatsAppWebhooks.Event> events = WhatsAppWebhooks.parse(json("{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":["
				+ "{\"field\":\"messages\",\"value\":{\"metadata\":{\"phone_number_id\":\"P1\"},"
				+ "\"messages\":[{\"from\":\"5511\",\"id\":\"wamid.a\",\"type\":\"text\",\"text\":{\"body\":\"oi\"}}],"
				+ "\"statuses\":[{\"id\":\"wamid.b\",\"status\":\"delivered\",\"timestamp\":\"1700000000\"}]}}]}]}"));
		assertThat(events).containsExactly(
				new WhatsAppWebhooks.Inbound("P1", "+5511", "wamid.a", new ChannelInput.Text("oi")),
				new WhatsAppWebhooks.Status("P1", "wamid.b", DeliveryStatus.DELIVERED, Instant.ofEpochSecond(1_700_000_000L), List.of()));
	}

	@Test
	void ignoresOtherObjectsFieldsAndMalformedEvents() {
		assertThat(WhatsAppWebhooks.parse(json("{\"object\":\"page\"}"))).isEmpty();
		assertThat(WhatsAppWebhooks.parse(json("{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":["
				+ "{\"field\":\"account_update\",\"value\":{}},"
				+ "{\"field\":\"messages\",\"value\":{\"messages\":[{\"from\":\"1\",\"id\":\"x\",\"type\":\"text\",\"text\":{\"body\":\"a\"}}]}},"
				+ "{\"field\":\"messages\",\"value\":{\"metadata\":{\"phone_number_id\":\"P\"},\"statuses\":[{\"id\":\"z\",\"status\":\"estranho\"}]}}"
				+ "]}]}"))).isEmpty();
		assertThat(WhatsAppWebhooks.parse(json("[]"))).isEmpty();
	}

	@Test
	void statusCarriesTheMetaErrors() {
		var events = WhatsAppWebhooks.parse(json("{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":[{\"field\":\"messages\","
				+ "\"value\":{\"metadata\":{\"phone_number_id\":\"P\"},\"statuses\":[{\"id\":\"w\",\"status\":\"failed\",\"timestamp\":\"1700000000\","
				+ "\"errors\":[{\"code\":131047,\"title\":\"Re-engagement\"}]}]}}]}]}"));
		assertThat(((WhatsAppWebhooks.Status) events.get(0)).errors()).containsExactly("131047: Re-engagement");
	}

	@Test
	void signatureAcceptsOnlyHmacSha256OfTheExactBody() throws Exception {
		byte[] raw = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
		String good = "sha256=" + hmac(raw, "s3cr3t");
		assertThat(WhatsAppWebhooks.isValidSignature(raw, good, "s3cr3t")).isTrue();
		assertThat(WhatsAppWebhooks.isValidSignature(raw, good, "outro")).isFalse();
		assertThat(WhatsAppWebhooks.isValidSignature("{\"a\":2}".getBytes(StandardCharsets.UTF_8), good, "s3cr3t")).isFalse();
		assertThat(WhatsAppWebhooks.isValidSignature(raw, "sha256=abc", "s3cr3t")).isFalse();
		assertThat(WhatsAppWebhooks.isValidSignature(raw, "sha256=zz", "s3cr3t")).isFalse();
		assertThat(WhatsAppWebhooks.isValidSignature(raw, good, null)).isFalse();
		assertThat(WhatsAppWebhooks.isValidSignature(raw, good, "")).isFalse();
		assertThat(WhatsAppWebhooks.isValidSignature(null, good, "s3cr3t")).isFalse();
		assertThat(WhatsAppWebhooks.isValidSignature(raw, null, "s3cr3t")).isFalse();
		assertThat(WhatsAppWebhooks.isValidSignature(raw, good.replace("sha256=", "sha1="), "s3cr3t")).isFalse();
	}

	@Test
	void safeEqualComparesTextAndRefusesNulls() {
		assertThat(WhatsAppWebhooks.safeEqual("abc", "abc")).isTrue();
		assertThat(WhatsAppWebhooks.safeEqual("abc", "abd")).isFalse();
		assertThat(WhatsAppWebhooks.safeEqual("abc", "abcd")).isFalse();
		assertThat(WhatsAppWebhooks.safeEqual(null, "abc")).isFalse();
		assertThat(WhatsAppWebhooks.safeEqual("abc", null)).isFalse();
		assertThat(WhatsAppWebhooks.safeEqual(null, null)).isFalse();
	}

	@Test
	void aStatusNeverRegresses() {
		assertThat(WhatsAppWebhookService.canTransition(DeliveryStatus.SENT, DeliveryStatus.DELIVERED)).isTrue();
		assertThat(WhatsAppWebhookService.canTransition(DeliveryStatus.DELIVERED, DeliveryStatus.READ)).isTrue();
		assertThat(WhatsAppWebhookService.canTransition(DeliveryStatus.READ, DeliveryStatus.DELIVERED)).isFalse();
		assertThat(WhatsAppWebhookService.canTransition(DeliveryStatus.DELIVERED, DeliveryStatus.DELIVERED)).isFalse();
		assertThat(WhatsAppWebhookService.canTransition(DeliveryStatus.SENT, DeliveryStatus.FAILED)).isTrue();
		assertThat(WhatsAppWebhookService.canTransition(DeliveryStatus.DELIVERED, DeliveryStatus.FAILED)).isFalse();
		assertThat(WhatsAppWebhookService.canTransition(DeliveryStatus.FAILED, DeliveryStatus.DELIVERED)).isTrue();
	}

	private static String hmac(byte[] data, String secret) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		return HexFormat.of().formatHex(mac.doFinal(data));
	}
}
