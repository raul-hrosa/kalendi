package com.rhrosa.automation.partners;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import org.springframework.stereotype.Component;

/**
 * Confere o segredo compartilhado com a landing page. A comparação é em tempo constante (sobre o hash dos dois
 * lados, que têm sempre o mesmo tamanho) e, sem chave configurada, ninguém passa: falhar fechado.
 */
@Component
public class PartnerKeyGuard {

	private final byte[] expected;

	PartnerKeyGuard(PartnerProperties properties) {
		this.expected = properties.apiKey() == null ? null : sha256(properties.apiKey());
	}

	public boolean configured() {
		return expected != null;
	}

	public boolean accepts(String received) {
		if (expected == null || received == null || received.isBlank()) {
			return false;
		}
		return MessageDigest.isEqual(expected, sha256(received.trim()));
	}

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
