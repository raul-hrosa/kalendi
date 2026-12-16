package com.rhrosa.automation.common.ratelimit;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;

/**
 * Rate limit por janela fixa, com o contador no Postgres: vale para todas as instâncias da API.
 * Cada chamada é uma transação própria (REQUIRES_NEW), para o contador sobreviver ao rollback de
 * quem chamou (ex.: um login que falha e lança exceção).
 */
@Component
public class RateLimiter {

	static final String MESSAGE = "Muitas tentativas. Aguarde um pouco e tente de novo.";

	private final JdbcClient jdbc;

	RateLimiter(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Resultado de uma contagem: tentativas na janela atual e quando ela termina. */
	public record Hit(int count, Instant windowEndsAt) {
	}

	/** Conta uma tentativa e lança 429 RATE_LIMITED se passar do limite. Devolve a contagem. */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public Hit consume(String key, RateLimit rule) {
		Instant now = Instant.now();
		Instant windowEnd = now.plus(rule.window());
		// Um único upsert atômico: a janela vencida recomeça em 1, a vigente soma 1.
		Hit hit = jdbc.sql("""
				INSERT INTO rate_limits (key, hits, window_ends_at) VALUES (:key, 1, :windowEnd)
				ON CONFLICT (key) DO UPDATE SET
				  hits = CASE WHEN rate_limits.window_ends_at <= :now THEN 1 ELSE rate_limits.hits + 1 END,
				  window_ends_at = CASE WHEN rate_limits.window_ends_at <= :now THEN :windowEnd
				                        ELSE rate_limits.window_ends_at END
				RETURNING hits, window_ends_at
				""")
				.param("key", key).param("now", Timestamp.from(now)).param("windowEnd", Timestamp.from(windowEnd))
				.query((rs, i) -> new Hit(rs.getInt("hits"), rs.getTimestamp("window_ends_at").toInstant()))
				.single();
		if (hit.count() > rule.limit()) {
			throw limited(hit.windowEndsAt(), now);
		}
		return hit;
	}

	/** Lança 429 se a chave já atingiu o limite, sem contar esta chamada. */
	@Transactional(readOnly = true)
	public void assertBelow(String key, RateLimit rule) {
		Instant now = Instant.now();
		jdbc.sql("SELECT hits, window_ends_at FROM rate_limits WHERE key = :key").param("key", key)
				.query((rs, i) -> new Hit(rs.getInt("hits"), rs.getTimestamp("window_ends_at").toInstant()))
				.optional()
				.filter(h -> h.windowEndsAt().isAfter(now) && h.count() >= rule.limit())
				.ifPresent(h -> {
					throw limited(h.windowEndsAt(), now);
				});
	}

	/** Remove as janelas vencidas, para a tabela não crescer. */
	@Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT10M")
	@Transactional
	public int purgeExpired() {
		return jdbc.sql("DELETE FROM rate_limits WHERE window_ends_at <= now()").update();
	}

	private static AppException limited(Instant windowEnd, Instant now) {
		long seconds = Math.max(1, (long) Math.ceil((windowEnd.toEpochMilli() - now.toEpochMilli()) / 1000.0));
		return new AppException(ErrorCode.RATE_LIMITED, MESSAGE, HttpStatus.TOO_MANY_REQUESTS,
				Map.of("retryAfterSeconds", seconds));
	}
}
