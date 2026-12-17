package com.rhrosa.automation.channels;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class ChannelSecretsTest {

	private static final String KEY = Base64.getEncoder().encodeToString(filled(1));
	private static final String OTHER_KEY = Base64.getEncoder().encodeToString(filled(2));

	private static byte[] filled(int value) {
		byte[] key = new byte[32];
		Arrays.fill(key, (byte) value);
		return key;
	}

	@Test
	void sealsAndOpensWithARandomIvEachTime() {
		String sealed = ChannelSecrets.encrypt("token-123", KEY);
		assertThat(sealed).doesNotContain("token-123").startsWith("v1.");
		assertThat(ChannelSecrets.decrypt(sealed, KEY)).isEqualTo("token-123");
		assertThat(ChannelSecrets.encrypt("token-123", KEY)).isNotEqualTo(sealed);
	}

	@Test
	void opensAValueSealedByTheNestJsApi() {
		// Gerado por apps/api/src/channels/channel-secrets.ts com a chave de 32 bytes 0x01.
		assertThat(ChannelSecrets.decrypt("v1.Bj_oVYRAwiTe-hik.GDPhCKmyd-KJlChHErFK-A.pxkOpUwv6iXE", KEY))
				.isEqualTo("token-123");
	}

	@Test
	void refusesTheWrongKeyATamperedValueAndABadFormat() {
		String sealed = ChannelSecrets.encrypt("token-123", KEY);
		assertThatThrownBy(() -> ChannelSecrets.decrypt(sealed, OTHER_KEY)).isInstanceOf(IllegalArgumentException.class);
		String[] parts = sealed.split("\\.");
		parts[3] = Base64.getUrlEncoder().withoutPadding().encodeToString("outro".getBytes());
		assertThatThrownBy(() -> ChannelSecrets.decrypt(String.join(".", parts), KEY))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> ChannelSecrets.decrypt("v2.a.b.c", KEY)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> ChannelSecrets.decrypt("lixo", KEY)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void theKeyMustBe32BytesInBase64() {
		assertThat(ChannelSecrets.isValidKey(KEY)).isTrue();
		assertThat(ChannelSecrets.isValidKey("curta")).isFalse();
		assertThat(ChannelSecrets.isValidKey(Base64.getEncoder().encodeToString(new byte[16]))).isFalse();
		assertThatThrownBy(() -> ChannelSecrets.encrypt("x", "curta")).isInstanceOf(IllegalArgumentException.class);
	}
}
