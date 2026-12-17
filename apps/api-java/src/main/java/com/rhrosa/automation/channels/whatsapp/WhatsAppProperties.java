package com.rhrosa.automation.channels.whatsapp;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import com.rhrosa.automation.channels.ChannelSecrets;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Pattern;

/**
 * WhatsApp Cloud API (spec 4.5). Tudo é opcional: sem os segredos o canal fica desligado. Variável vazia conta como
 * ausente, como no NestJS.
 */
@Validated
@ConfigurationProperties("whatsapp")
public record WhatsAppProperties(
		@Pattern(regexp = "v\\d+\\.\\d+", message = "WHATSAPP_API_VERSION usa o formato v23.0") String apiVersion,
		String graphUrl,
		/** Segredo do app na Meta: valida a assinatura X-Hub-Signature-256 do webhook. */
		String appSecret,
		/** Token combinado com a Meta na verificação do webhook. */
		String verifyToken,
		/** Só desenvolvimento: usado quando o canal não tem token próprio. */
		String accessToken,
		/** Criptografia dos tokens guardados no banco: 32 bytes em base64 (openssl rand -base64 32). */
		String secretsKey) {

	public static final String DEFAULT_API_VERSION = "v23.0";
	public static final String DEFAULT_GRAPH_URL = "https://graph.facebook.com";

	public WhatsAppProperties {
		apiVersion = blankTo(apiVersion, DEFAULT_API_VERSION);
		graphUrl = blankTo(graphUrl, DEFAULT_GRAPH_URL);
		appSecret = blankTo(appSecret, null);
		verifyToken = blankTo(verifyToken, null);
		accessToken = blankTo(accessToken, null);
		secretsKey = blankTo(secretsKey, null);
	}

	private static String blankTo(String value, String fallback) {
		return value == null || value.isBlank() ? fallback : value.strip();
	}

	@AssertTrue(message = "CHANNEL_SECRETS_KEY precisa ter 32 bytes em base64 (openssl rand -base64 32)")
	public boolean isSecretsKeyValid() {
		return secretsKey == null || ChannelSecrets.isValidKey(secretsKey);
	}
}
