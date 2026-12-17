package com.rhrosa.automation.partners;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PartnerKeyGuardTest {

	private static final String KEY = "chave-da-landing-com-bastante-entropia-0123456789";

	@Test
	void onlyTheConfiguredKeyIsAccepted() {
		var guard = new PartnerKeyGuard(new PartnerProperties(null, KEY));
		assertThat(guard.accepts(KEY)).isTrue();
		assertThat(guard.accepts(KEY + "x")).isFalse();
		assertThat(guard.accepts("outra")).isFalse();
		assertThat(guard.accepts("")).isFalse();
		assertThat(guard.accepts(null)).isFalse();
	}

	@Test
	void withoutAConfiguredKeyTheEndpointStaysClosedForEveryone() {
		var guard = new PartnerKeyGuard(new PartnerProperties(null, null));
		assertThat(guard.configured()).isFalse();
		assertThat(guard.accepts(null)).isFalse();
		assertThat(guard.accepts("")).isFalse();
		assertThat(guard.accepts("qualquer-coisa")).isFalse();
	}

	@Test
	void aBlankConfiguredKeyCountsAsNoKey() {
		var guard = new PartnerKeyGuard(new PartnerProperties(null, "   "));
		assertThat(guard.configured()).isFalse();
		assertThat(guard.accepts("   ")).isFalse();
	}
}
