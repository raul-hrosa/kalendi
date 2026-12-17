package com.rhrosa.automation.appointments;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * O que a lista de contatos mostra das sessões de cada paciente, agregado no banco: quantas, quantas realizadas,
 * a próxima confirmada e o que falta receber (sessões realizadas e ainda não pagas, no preço do serviço).
 */
public record ContactStats(UUID contactId, Long appointments, Long completed, Instant nextSession, Long unpaidCount,
		BigDecimal unpaidTotal) {

	/** O que ainda falta receber, em centavos. */
	public long receivableCents() {
		return unpaidTotal.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValue();
	}
}
