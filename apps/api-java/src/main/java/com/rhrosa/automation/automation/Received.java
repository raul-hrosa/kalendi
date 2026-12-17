package com.rhrosa.automation.automation;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * O que a entrada devolve. {@code processed} termina quando o bot respondeu: os canais não esperam por ele, os
 * testes sim. {@code messageId} é nulo numa mensagem repetida.
 */
public record Received(UUID tenantId, UUID conversationId, UUID messageId, boolean duplicate,
		CompletableFuture<Void> processed) {
}
