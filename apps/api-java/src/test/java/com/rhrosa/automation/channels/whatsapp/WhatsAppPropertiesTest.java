package com.rhrosa.automation.channels.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class WhatsAppPropertiesTest {

	@Test
	void blankVariablesCountAsMissingAndTheDefaultsApply() {
		var p = new WhatsAppProperties("", " ", "", "", "", "");
		assertThat(p.apiVersion()).isEqualTo("v23.0");
		assertThat(p.graphUrl()).isEqualTo("https://graph.facebook.com");
		assertThat(p.appSecret()).isNull();
		assertThat(p.verifyToken()).isNull();
		assertThat(p.accessToken()).isNull();
		assertThat(p.secretsKey()).isNull();
		assertThat(p.isSecretsKeyValid()).isTrue();
	}

	@Test
	void refusesASecretsKeyThatIsNot32BytesInBase64() {
		assertThat(new WhatsAppProperties(null, null, null, null, null, "curta").isSecretsKeyValid()).isFalse();
		assertThat(new WhatsAppProperties(null, null, null, null, null, "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=").isSecretsKeyValid()).isTrue();
	}
}
