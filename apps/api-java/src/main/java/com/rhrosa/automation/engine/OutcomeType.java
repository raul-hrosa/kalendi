package com.rhrosa.automation.engine;

/** Tipos de resultado de conversa registrados pelos módulos (spec 3.16). */
public enum OutcomeType {
	APPOINTMENT_CREATED("appointment.created"), FAQ_ANSWERED("faq.answered"), FAQ_UNANSWERED("faq.unanswered");

	private final String key;

	OutcomeType(String key) {
		this.key = key;
	}

	public String key() {
		return key;
	}
}
