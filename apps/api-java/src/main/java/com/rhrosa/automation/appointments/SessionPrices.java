package com.rhrosa.automation.appointments;

import java.math.BigDecimal;

/**
 * Valor de uma sessão: o da própria sessão vence o combinado com o paciente, que vence o do serviço. Quando a sessão é
 * realizada, o valor fica gravado nela, e mudar o preço depois não altera o histórico. As consultas que somam dinheiro
 * repetem esta ordem em {@code coalesce(a.price, c.sessionPrice, s.price)}.
 */
public final class SessionPrices {

	public enum Source {
		SESSION, PATIENT, SERVICE
	}

	public record Effective(BigDecimal amount, Source source) {
	}

	private static final Effective NONE = new Effective(null, null);

	private SessionPrices() {
	}

	public static Effective of(Appointment a) {
		if (a.getPrice() != null) {
			return new Effective(a.getPrice(), Source.SESSION);
		}
		if (a.getContact().getSessionPrice() != null) {
			return new Effective(a.getContact().getSessionPrice(), Source.PATIENT);
		}
		if (a.getService().getPrice() != null) {
			return new Effective(a.getService().getPrice(), Source.SERVICE);
		}
		return NONE;
	}
}
