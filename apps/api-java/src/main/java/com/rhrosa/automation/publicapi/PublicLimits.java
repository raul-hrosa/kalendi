package com.rhrosa.automation.publicapi;

import java.time.Duration;

import com.rhrosa.automation.common.ratelimit.RateLimit;

/** Limites das rotas públicas (todas por hora), guardados no Postgres e válidos para todas as instâncias. */
final class PublicLimits {

	static final Duration HOUR = Duration.ofHours(1);
	/** Pedidos de sessão: por IP, por empresa e por telefone. */
	static final RateLimit REQUESTS_PER_IP = new RateLimit(10, HOUR);
	static final RateLimit REQUESTS_PER_TENANT = new RateLimit(40, HOUR);
	static final RateLimit REQUESTS_PER_PHONE = new RateLimit(3, HOUR);
	/** Pedidos de link de acesso: por IP e por e-mail. */
	static final RateLimit ACCESS_PER_IP = new RateLimit(10, HOUR);
	static final RateLimit ACCESS_PER_EMAIL = new RateLimit(3, HOUR);
	/** Máximo de pedidos pendentes de um mesmo telefone; o excedente é descartado em silêncio. */
	static final int MAX_PENDING_PER_PHONE = 2;

	private PublicLimits() {
	}
}
