package com.rhrosa.automation.mail;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

/** Envio pela API do Resend com o HttpClient do JDK (sem SDK), sempre com timeout. */
public class ResendMailer implements Mailer {

	public static final URI ENDPOINT = URI.create("https://api.resend.com/emails");
	public static final Duration TIMEOUT = Duration.ofSeconds(10);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final String apiKey;
	private final String from;
	private final URI endpoint;
	private final Duration timeout;
	private final HttpClient client;

	public ResendMailer(String apiKey, String from, URI endpoint, Duration timeout) {
		this.apiKey = apiKey;
		this.from = from;
		this.endpoint = endpoint;
		this.timeout = timeout;
		this.client = HttpClient.newBuilder().connectTimeout(timeout).build();
	}

	@Override
	public void send(MailMessage message) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("from", from);
		payload.put("to", List.of(message.to()));
		if (message.bcc() != null) {
			payload.put("bcc", List.of(message.bcc()));
		}
		payload.put("subject", message.subject());
		payload.put("text", message.text());
		if (message.html() != null) {
			payload.put("html", message.html());
		}
		String json = JSON.writeValueAsString(payload);
		HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(timeout)
				.header("Authorization", "Bearer " + apiKey).header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(json)).build();
		try {
			HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
			if (response.statusCode() / 100 != 2) {
				throw new MailException("Resend recusou o e-mail (HTTP " + response.statusCode() + ")");
			}
		} catch (IOException e) {
			throw new MailException("Falha ao falar com o Resend: " + e.getClass().getSimpleName(), e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new MailException("Envio interrompido", e);
		}
	}
}
