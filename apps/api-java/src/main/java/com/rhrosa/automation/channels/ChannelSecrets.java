package com.rhrosa.automation.channels;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Segredos de canal (tokens da Meta) guardados em {@code channel_accounts.config} (spec 3.4 e 17.4): AES-256-GCM com
 * a chave de {@code CHANNEL_SECRETS_KEY}, que fica fora do banco. Mesmo formato do NestJS, então um token gravado por
 * uma API abre na outra: {@code v1.<iv>.<tag>.<cifra>}, cada parte em base64url sem padding. O prefixo de versão
 * permite trocar de chave depois (rotação).
 */
public final class ChannelSecrets {

	private static final String VERSION = "v1";
	private static final int IV_BYTES = 12;
	private static final int TAG_BITS = 128;
	private static final int TAG_BYTES = TAG_BITS / 8;
	private static final int KEY_BYTES = 32;
	private static final SecureRandom RANDOM = new SecureRandom();
	private static final Base64.Encoder URL = Base64.getUrlEncoder().withoutPadding();

	private ChannelSecrets() {
	}

	/** Chave de 32 bytes em base64. */
	public static boolean isValidKey(String base64Key) {
		try {
			return base64Key != null && Base64.getDecoder().decode(base64Key).length == KEY_BYTES;
		}
		catch (IllegalArgumentException e) {
			return false;
		}
	}

	public static String encrypt(String plain, String base64Key) {
		byte[] iv = new byte[IV_BYTES];
		RANDOM.nextBytes(iv);
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, key(base64Key), new GCMParameterSpec(TAG_BITS, iv));
			byte[] sealed = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
			// o Java devolve cifra + tag; o formato guarda a tag antes da cifra
			int split = sealed.length - TAG_BYTES;
			byte[] data = java.util.Arrays.copyOfRange(sealed, 0, split);
			byte[] tag = java.util.Arrays.copyOfRange(sealed, split, sealed.length);
			return String.join(".", VERSION, URL.encodeToString(iv), URL.encodeToString(tag), URL.encodeToString(data));
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException("Falha ao criptografar o segredo", e);
		}
	}

	/** Lança {@link IllegalArgumentException} se a chave estiver errada, o formato for outro ou o valor tiver sido adulterado. */
	public static String decrypt(String sealed, String base64Key) {
		String[] parts = sealed == null ? new String[0] : sealed.split("\\.", -1);
		if (parts.length != 4 || !VERSION.equals(parts[0]) || parts[1].isEmpty() || parts[2].isEmpty() || parts[3].isEmpty()) {
			throw new IllegalArgumentException("Segredo em formato inválido");
		}
		try {
			byte[] iv = Base64.getUrlDecoder().decode(parts[1]);
			byte[] tag = Base64.getUrlDecoder().decode(parts[2]);
			byte[] data = Base64.getUrlDecoder().decode(parts[3]);
			byte[] joined = new byte[data.length + tag.length];
			System.arraycopy(data, 0, joined, 0, data.length);
			System.arraycopy(tag, 0, joined, data.length, tag.length);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, key(base64Key), new GCMParameterSpec(TAG_BITS, iv));
			return new String(cipher.doFinal(joined), StandardCharsets.UTF_8);
		}
		catch (GeneralSecurityException | IllegalArgumentException e) {
			throw new IllegalArgumentException("Segredo inválido ou chave errada", e);
		}
	}

	private static SecretKeySpec key(String base64Key) {
		if (!isValidKey(base64Key)) {
			throw new IllegalArgumentException("CHANNEL_SECRETS_KEY precisa ter 32 bytes em base64");
		}
		return new SecretKeySpec(Base64.getDecoder().decode(base64Key), "AES");
	}
}
