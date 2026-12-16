package com.rhrosa.automation.common.ratelimit;

import java.time.Duration;

/** Regra de janela fixa: no máximo {@code limit} tentativas a cada {@code window}. */
public record RateLimit(int limit, Duration window) {
}
