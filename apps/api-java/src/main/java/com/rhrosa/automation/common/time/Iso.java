package com.rhrosa.automation.common.time;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** Datas no contrato da API: ISO 8601 em UTC com milissegundos, como o JavaScript escreve. */
public final class Iso {

	private static final DateTimeFormatter MILLIS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
			.withZone(ZoneOffset.UTC);

	private Iso() {
	}

	public static String format(Instant instant) {
		return instant == null ? null : MILLIS.format(instant);
	}
}
