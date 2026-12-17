package com.rhrosa.automation.common.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * Token de uso único (verificação de e-mail, convite, redefinição de senha). Tem 256 bits aleatórios, então o
 * SHA-256 basta como hash; só o hash vai para o banco.
 */
public final class OpaqueToken {

	private static final SecureRandom RANDOM = new SecureRandom();
	private static final Pattern WELL_FORMED = Pattern.compile("^[\\w-]{20,100}$");

	private OpaqueToken() {
	}

	public static String generate() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	public static String hash(String token) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Barra o lixo antes de ir ao banco. */
	public static boolean wellFormed(String token) {
		return token != null && WELL_FORMED.matcher(token).matches();
	}
}
