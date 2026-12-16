package com.rhrosa.automation.common.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.support.PostgresIT;

class RateLimiterIT extends PostgresIT {

	private static final RateLimit THREE_PER_MINUTE = new RateLimit(3, Duration.ofMinutes(1));

	@Autowired
	RateLimiter limiter;
	@Autowired
	JdbcTemplate jdbc;

	private static String key() {
		return "t:" + UUID.randomUUID();
	}

	@Test
	void allowsUpToTheLimitAndThenBlocksWithRetryAfter() {
		String key = key();
		for (int i = 1; i <= 3; i++) {
			assertThat(limiter.consume(key, THREE_PER_MINUTE).count()).isEqualTo(i);
		}
		assertThatThrownBy(() -> limiter.consume(key, THREE_PER_MINUTE)).isInstanceOfSatisfying(AppException.class,
				e -> {
					assertThat(e.code()).isEqualTo(ErrorCode.RATE_LIMITED);
					assertThat(e.status().value()).isEqualTo(429);
					assertThat(e.details()).hasToString("{retryAfterSeconds=60}");
				});
	}

	@Test
	void keysAreIndependent() {
		String a = key();
		for (int i = 0; i < 3; i++) {
			limiter.consume(a, THREE_PER_MINUTE);
		}
		assertThatCode(() -> limiter.consume(key(), THREE_PER_MINUTE)).doesNotThrowAnyException();
	}

	@Test
	void aNewWindowStartsOverAfterTheOldOneExpires() {
		String key = key();
		for (int i = 0; i < 3; i++) {
			limiter.consume(key, THREE_PER_MINUTE);
		}
		jdbc.update("UPDATE rate_limits SET window_ends_at = now() - interval '1 second' WHERE key = ?", key);
		assertThat(limiter.consume(key, THREE_PER_MINUTE).count()).isEqualTo(1);
	}

	@Test
	void assertBelowDoesNotCountAndBlocksOnlyAtTheLimit() {
		String key = key();
		limiter.consume(key, THREE_PER_MINUTE);
		limiter.consume(key, THREE_PER_MINUTE);
		for (int i = 0; i < 5; i++) {
			limiter.assertBelow(key, THREE_PER_MINUTE);
		}
		limiter.consume(key, THREE_PER_MINUTE);
		assertThatThrownBy(() -> limiter.assertBelow(key, THREE_PER_MINUTE)).isInstanceOf(AppException.class);
		assertThat(jdbc.queryForObject("SELECT hits FROM rate_limits WHERE key = ?", Integer.class, key))
				.isEqualTo(3);
	}

	@Test
	void concurrentCallsNeverLoseACount() throws Exception {
		String key = key();
		RateLimit generous = new RateLimit(1000, Duration.ofMinutes(1));
		try (var pool = java.util.concurrent.Executors.newFixedThreadPool(8)) {
			var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
			for (int i = 0; i < 40; i++) {
				futures.add(pool.submit(() -> limiter.consume(key, generous)));
			}
			for (var f : futures) {
				f.get();
			}
		}
		assertThat(jdbc.queryForObject("SELECT hits FROM rate_limits WHERE key = ?", Integer.class, key))
				.isEqualTo(40);
	}

	@Test
	void purgeRemovesOnlyExpiredWindows() {
		String old = key();
		String fresh = key();
		limiter.consume(old, THREE_PER_MINUTE);
		limiter.consume(fresh, THREE_PER_MINUTE);
		jdbc.update("UPDATE rate_limits SET window_ends_at = now() - interval '1 hour' WHERE key = ?", old);
		limiter.purgeExpired();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM rate_limits WHERE key = ?", Integer.class, old))
				.isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM rate_limits WHERE key = ?", Integer.class, fresh))
				.isEqualTo(1);
	}
}
