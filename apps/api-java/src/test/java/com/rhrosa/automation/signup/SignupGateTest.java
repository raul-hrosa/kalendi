package com.rhrosa.automation.signup;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;

import org.junit.jupiter.api.Test;

import com.rhrosa.automation.config.AppProperties;

/** O cadastro aberto: fechado em produção por padrão, e o que o dono pedir em SIGNUP_ENABLED vence. */
class SignupGateTest {

	private static SignupGate gate(String nodeEnv, String explicit) {
		return new SignupGate(new AppProperties(nodeEnv, URI.create("http://localhost:3000"), 0, "j".repeat(32), null, "db"),
				explicit);
	}

	@Test
	void withoutAnExplicitChoiceItIsOpenOutsideProductionAndClosedInProduction() {
		assertThat(gate("development", "").isOpen()).isTrue();
		assertThat(gate("test", null).isOpen()).isTrue();
		assertThat(gate("production", "").isOpen()).isFalse();
		assertThat(gate("production", null).isOpen()).isFalse();
	}

	@Test
	void anExplicitChoiceWinsInAnyEnvironment() {
		assertThat(gate("production", "true").isOpen()).isTrue();
		assertThat(gate("development", "false").isOpen()).isFalse();
		assertThat(gate("production", " TRUE ").isOpen()).isTrue();
	}

	@Test
	void anythingThatIsNotTrueCountsAsClosedSoATypoNeverOpensTheDoor() {
		assertThat(gate("production", "talvez").isOpen()).isFalse();
		assertThat(gate("development", "1").isOpen()).isFalse();
	}
}
