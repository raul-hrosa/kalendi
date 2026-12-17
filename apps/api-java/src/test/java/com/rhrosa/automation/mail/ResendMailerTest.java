package com.rhrosa.automation.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ResendMailerTest {

	private HttpServer server;
	private final AtomicReference<String> auth = new AtomicReference<>();
	private final AtomicReference<String> body = new AtomicReference<>();
	private volatile int status = 200;
	private volatile long delayMillis = 0;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/emails", exchange -> {
			auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
			body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			try {
				Thread.sleep(delayMillis);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			exchange.sendResponseHeaders(status, -1);
			exchange.close();
		});
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private ResendMailer mailer(Duration timeout) {
		URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/emails");
		return new ResendMailer("re_chave", "Agenda <nao-responda@exemplo.com>", endpoint, timeout);
	}

	@Test
	void sendsTheMessageWithTheBearerKeyAndTheExpectedJson() throws Exception {
		mailer(Duration.ofSeconds(5)).send(new MailMessage("ana@exemplo.com", "Assunto", "Corpo\ncom linhas"));

		assertThat(auth.get()).isEqualTo("Bearer re_chave");
		JsonNode json = JsonMapper.builder().build().readTree(body.get());
		assertThat(json.get("from").asString()).isEqualTo("Agenda <nao-responda@exemplo.com>");
		assertThat(json.get("to").get(0).asString()).isEqualTo("ana@exemplo.com");
		assertThat(json.get("subject").asString()).isEqualTo("Assunto");
		assertThat(json.get("text").asString()).isEqualTo("Corpo\ncom linhas");
	}

	@Test
	void theHtmlPartTravelsNextToTheTextWhenTheMessageHasOne() throws Exception {
		mailer(Duration.ofSeconds(5)).send(new MailMessage("ana@exemplo.com", "Assunto", "Corpo", "<p>Corpo</p>", null));

		JsonNode json = JsonMapper.builder().build().readTree(body.get());
		assertThat(json.get("html").asString()).isEqualTo("<p>Corpo</p>");
		assertThat(json.get("text").asString()).isEqualTo("Corpo");
	}

	@Test
	void withoutAnHtmlPartTheJsonHasNoHtmlField() throws Exception {
		mailer(Duration.ofSeconds(5)).send(new MailMessage("ana@exemplo.com", "Assunto", "Corpo"));

		assertThat(JsonMapper.builder().build().readTree(body.get()).has("html")).isFalse();
	}

	@Test
	void theHiddenCopyGoesInTheBccFieldWhenTheMessageHasOne() throws Exception {
		mailer(Duration.ofSeconds(5)).send(new MailMessage("ana@exemplo.com", "Assunto", "Corpo").withBcc("dono@exemplo.com"));

		JsonNode json = JsonMapper.builder().build().readTree(body.get());
		assertThat(json.get("bcc").size()).isEqualTo(1);
		assertThat(json.get("bcc").get(0).asString()).isEqualTo("dono@exemplo.com");
		assertThat(json.get("to").get(0).asString()).isEqualTo("ana@exemplo.com");
	}

	@Test
	void withoutACopyTheJsonHasNoBccField() throws Exception {
		mailer(Duration.ofSeconds(5)).send(new MailMessage("ana@exemplo.com", "Assunto", "Corpo"));

		assertThat(JsonMapper.builder().build().readTree(body.get()).has("bcc")).isFalse();
	}

	@Test
	void aRefusalFromTheProviderIsAnException() {
		status = 422;
		assertThatThrownBy(() -> mailer(Duration.ofSeconds(5)).send(new MailMessage("a@b.co", "x", "y")))
				.isInstanceOf(MailException.class).hasMessageContaining("HTTP 422");
	}

	@Test
	void aSlowProviderTimesOutInsteadOfHangingTheCaller() {
		delayMillis = 1500;
		assertThatThrownBy(() -> mailer(Duration.ofMillis(200)).send(new MailMessage("a@b.co", "x", "y")))
				.isInstanceOf(MailException.class);
	}

	@Test
	void theErrorMessageNeverCarriesTheApiKeyOrTheRecipient() {
		status = 500;
		assertThatThrownBy(() -> mailer(Duration.ofSeconds(5)).send(new MailMessage("segredo@b.co", "x", "y")))
				.satisfies(e -> assertThat(e.getMessage()).doesNotContain("re_chave").doesNotContain("segredo@b.co"));
	}
}
