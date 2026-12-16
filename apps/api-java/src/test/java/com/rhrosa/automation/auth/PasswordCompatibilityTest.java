package com.rhrosa.automation.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordCompatibilityTest {

	/** Hash gerado pelo @node-rs/argon2 do NestJS para a senha "senha-correta-123". */
	private static final String NEST_HASH = "$argon2id$v=19$m=19456,t=2,p=1$5KSWXLfyPWqUZnqPp890gQ$XH5pyReIucX1SWD+P3AXmI0vMa+qZkff0Q8Ms/HDuE0";

	private final PasswordEncoder encoder = new PasswordConfig().passwordEncoder();

	@Test
	void verifiesAHashWrittenByTheNestApi() {
		assertThat(encoder.matches("senha-correta-123", NEST_HASH)).isTrue();
		assertThat(encoder.matches("senha-errada", NEST_HASH)).isFalse();
	}

	@Test
	void writesHashesWithTheSameParametersAsTheNestApi() {
		assertThat(encoder.encode("qualquer")).startsWith("$argon2id$v=19$m=19456,t=2,p=1$");
	}

	@Test
	void aGarbledHashNeverMatches() {
		assertThat(encoder.matches("x", "nao-e-um-hash")).isFalse();
		assertThat(encoder.matches("x", "")).isFalse();
	}
}
