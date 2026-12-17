package com.rhrosa.automation.simulator;

import java.time.Duration;

import com.rhrosa.automation.common.ratelimit.RateLimit;

/** Limites do simulador (spec 4.4), guardados no Postgres e válidos para todas as instâncias. */
final class SimulatorLimits {

	static final RateLimit SESSIONS_PER_IP = new RateLimit(10, Duration.ofHours(1));
	static final RateLimit MESSAGES_PER_IP = new RateLimit(30, Duration.ofMinutes(1));
	static final RateLimit MESSAGES_PER_TENANT = new RateLimit(600, Duration.ofMinutes(1));

	private SimulatorLimits() {
	}
}
