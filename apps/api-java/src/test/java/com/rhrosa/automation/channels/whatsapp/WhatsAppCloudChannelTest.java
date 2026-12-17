package com.rhrosa.automation.channels.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.rhrosa.automation.channels.ChannelSecrets;
import com.rhrosa.automation.config.AppProperties;
import com.rhrosa.automation.engine.Outbound;
import com.rhrosa.automation.messaging.ChannelAdapter.Target;
import com.rhrosa.automation.messaging.ChannelSendException;
import com.rhrosa.automation.support.GraphApiStub;

class WhatsAppCloudChannelTest {

	private static final String KEY = "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=";

	@BeforeEach
	void clean() {
		GraphApiStub.reset();
	}

	private static AppProperties app(String env) {
		return new AppProperties(env, URI.create("http://localhost:3000"), 0, "j".repeat(32), "s".repeat(32), null, "postgresql://x");
	}

	private static WhatsAppCloudChannel channel(String env) {
		return new WhatsAppCloudChannel(new WhatsAppProperties(null, GraphApiStub.url(), null, null, "env-token", KEY), app(env));
	}

	private static Target target(Map<String, Object> config) {
		return new Target(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "PNID", config, "+5511999990000");
	}

	@Test
	void sendsWithTheChannelsEncryptedTokenAndReturnsTheWamid() throws Exception {
		var result = channel("test").send(target(Map.of("phoneNumberId", "PNID",
				"accessTokenEnc", ChannelSecrets.encrypt("canal-token", KEY))), new Outbound.Plain("Oi"));
		assertThat(result.externalId()).isEqualTo(GraphApiStub.lastWamid());
		var call = GraphApiStub.calls().get(0);
		assertThat(call.path()).isEqualTo("/v23.0/PNID/messages");
		assertThat(call.authorization()).isEqualTo("Bearer canal-token");
		assertThat(call.body().get("to").asString()).isEqualTo("5511999990000");
		assertThat(call.body().get("type").asString()).isEqualTo("text");
	}

	@Test
	void fallsBackToTheChannelExternalIdWhenTheConfigHasNoPhoneNumberId() throws Exception {
		channel("test").send(target(Map.of()), new Outbound.Plain("Oi"));
		assertThat(GraphApiStub.calls().get(0).path()).isEqualTo("/v23.0/PNID/messages");
		assertThat(GraphApiStub.calls().get(0).authorization()).isEqualTo("Bearer env-token");
	}

	@ParameterizedTest
	@CsvSource({ "429,4,true", "500,1,true", "503,2,true", "400,130429,true", "400,131030,false", "401,190,false" })
	void classifiesTheMetaFailures(int status, int code, boolean retryable) {
		GraphApiStub.enqueue(status, "{\"error\":{\"message\":\"falhou env-token\",\"code\":" + code + "}}");
		assertThatThrownBy(() -> channel("test").send(target(Map.of()), new Outbound.Plain("Oi")))
				.isInstanceOfSatisfying(ChannelSendException.class, e -> {
					assertThat(e.isRetryable()).isEqualTo(retryable);
					assertThat(e.getMessage()).doesNotContain("env-token").contains("HTTP " + status);
				});
	}

	@Test
	void aDroppedConnectionIsRetryable() {
		GraphApiStub.enqueueDrop();
		assertThatThrownBy(() -> channel("test").send(target(Map.of()), new Outbound.Plain("Oi")))
				.isInstanceOfSatisfying(ChannelSendException.class, e -> assertThat(e.isRetryable()).isTrue());
	}

	@Test
	void aSuccessWithoutAWamidIsAPermanentFailure() {
		GraphApiStub.enqueue(200, "{\"messages\":[]}");
		assertThatThrownBy(() -> channel("test").send(target(Map.of()), new Outbound.Plain("Oi")))
				.isInstanceOfSatisfying(ChannelSendException.class, e -> assertThat(e.isRetryable()).isFalse());
	}

	@Test
	void inProductionItNeverUsesTheEnvironmentToken() {
		assertThatThrownBy(() -> channel("production").send(target(Map.of()), new Outbound.Plain("Oi")))
				.isInstanceOfSatisfying(ChannelSendException.class, e -> assertThat(e.isRetryable()).isFalse());
		assertThat(GraphApiStub.calls()).isEmpty();
	}

	@Test
	void aTokenThatCannotBeDecryptedIsAPermanentFailureAndNothingIsSent() {
		assertThatThrownBy(() -> channel("test").send(target(Map.of("accessTokenEnc", "v1.a.b.c")), new Outbound.Plain("Oi")))
				.isInstanceOfSatisfying(ChannelSendException.class, e -> assertThat(e.isRetryable()).isFalse());
		assertThat(GraphApiStub.calls()).isEmpty();
	}

	@Test
	void anEncryptedTokenWithoutTheSecretsKeyIsAPermanentFailure() {
		var noKey = new WhatsAppCloudChannel(new WhatsAppProperties(null, GraphApiStub.url(), null, null, null, null), app("test"));
		assertThatThrownBy(() -> noKey.send(target(Map.of("accessTokenEnc", ChannelSecrets.encrypt("t", KEY))), new Outbound.Plain("Oi")))
				.isInstanceOfSatisfying(ChannelSendException.class, e -> assertThat(e.isRetryable()).isFalse());
	}
}
