package com.rhrosa.automation.health;

/** Verifica se o banco responde. Lança exceção se não responder. */
public interface DatabaseProbe {

	void ping();
}
